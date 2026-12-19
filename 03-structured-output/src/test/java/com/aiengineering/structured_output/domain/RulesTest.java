package com.aiengineering.structured_output.domain;

import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.Category;
import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.Priority;
import com.aiengineering.structured_output.domain.model.Triage;
import com.aiengineering.structured_output.domain.rule.ActionRules;
import com.aiengineering.structured_output.domain.rule.Inputs;
import com.aiengineering.structured_output.domain.rule.InvoiceRules;
import com.aiengineering.structured_output.domain.rule.Json;
import com.aiengineering.structured_output.domain.rule.RetryMessage;
import com.aiengineering.structured_output.domain.rule.TriageRules;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The pure rules: no Spring, no model. */
class RulesTest {
    private static InvoiceData invoice(String vendor, String number, String total, String currency) {
        return new InvoiceData(vendor, number, total == null ? null : new BigDecimal(total), currency, List.of());
    }

    @Test
    void aCompleteInvoiceHasNoViolations() {
        assertThat(InvoiceRules.violations(invoice("ACME", "INV-1", "50.00", "USD"))).isEmpty();
        assertThat(InvoiceRules.violations(invoice("ACME", "INV-1", "0", "EUR"))).as("zero total is legal").isEmpty();
    }

    @Test
    void missingFieldsAreNamedOneByOne() {
        assertThat(InvoiceRules.violations(invoice(null, " ", null, null)))
                .containsExactly("vendor is missing", "invoiceNumber is missing", "total is missing", "currency is missing");
        assertThat(InvoiceRules.violations(null)).containsExactly("nothing was extracted");
    }

    @Test
    void totalAndCurrencyAreChecked() {
        assertThat(InvoiceRules.violations(invoice("A", "1", "-0.01", "USD"))).containsExactly("total must not be negative");
        for (String bad : new String[]{"usd", "US", "USDX", "$", "U5D"}) {
            assertThat(InvoiceRules.violations(invoice("A", "1", "1", bad))).as(bad).hasSize(1).first().asString().contains("3-letter ISO");
        }
    }

    @Test
    void triageNeedsBothEnumsAndAShortSummary() {
        assertThat(TriageRules.violations(new Triage(Category.BILLING, Priority.HIGH, "Charged twice."))).isEmpty();
        assertThat(TriageRules.violations(new Triage(null, null, " "))).containsExactly("category is missing", "priority is missing", "summary is missing");
        assertThat(TriageRules.violations(new Triage(Category.OTHER, Priority.LOW, "x".repeat(201)))).hasSize(1);
        assertThat(TriageRules.violations(null)).containsExactly("nothing was extracted");
    }

    @Test
    void anEmptyActionListIsValidButAnItemWithoutATaskIsNot() {
        assertThat(ActionRules.violations(List.of())).isEmpty();
        assertThat(ActionRules.violations(List.of(new ActionItem(null, "Send the deck", null)))).isEmpty();
        assertThat(ActionRules.violations(List.of(new ActionItem("Asha", "ok", null), new ActionItem("Ravi", " ", "Fri"))))
                .containsExactly("item 2: task is missing");
        assertThat(ActionRules.violations(null)).containsExactly("nothing was extracted");
        List<ActionItem> many = new ArrayList<>();
        for (int i = 0; i < 51; i++) many.add(new ActionItem(null, "t" + i, null));
        assertThat(ActionRules.violations(many)).containsExactly("at most 50 action items are accepted");
    }

    @Test
    void markdownFencesAreStrippedOnlyWhenPresent() {
        assertThat(Json.hasFence("```json\n{}\n```")).isTrue();
        assertThat(Json.hasFence("  ```\n{}\n```")).isTrue();
        assertThat(Json.hasFence("{}")).isFalse();
        assertThat(Json.stripFences("```json\n{\"a\":1}\n```")).isEqualTo("{\"a\":1}");
        assertThat(Json.stripFences("```\n{\"a\":1}```")).isEqualTo("{\"a\":1}");
        assertThat(Json.stripFences("  {\"a\":1}  ")).isEqualTo("{\"a\":1}");
        assertThat(Json.stripFences("```json")).isEmpty();
        assertThat(Json.stripFences(null)).isEmpty();
    }

    @Test
    void theRetryMessageRepeatsTheTextAndListsEveryProblem() {
        String m = RetryMessage.build("ORIGINAL TEXT", List.of("vendor is missing", "total is missing"));
        assertThat(m).startsWith("ORIGINAL TEXT").contains("- vendor is missing").contains("- total is missing").contains("never invent one");
    }

    @Test
    void textLimits() {
        assertThat(Inputs.text("hi")).isEqualTo("hi");
        assertThatThrownBy(() -> Inputs.text(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Inputs.text("  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Inputs.text("x".repeat(20_001))).hasMessageContaining("1 to 20000");
        assertThat(Inputs.text("x".repeat(20_000))).hasSize(20_000);
    }
}
