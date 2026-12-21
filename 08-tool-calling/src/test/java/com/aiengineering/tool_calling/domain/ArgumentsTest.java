package com.aiengineering.tool_calling.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.rule.Arguments;
import com.aiengineering.tool_calling.domain.rule.Catalogue;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The model writes the arguments, so each of these is something a model can really send. */
class ArgumentsTest {
    private static String problem(String tool, String arguments) {
        return Arguments.problem(Catalogue.find(tool).orElseThrow().schema(), arguments);
    }

    @Test
    void aValidCallOfEveryToolPasses() {
        Map<String, String> valid = Map.of(
                "order_status", "{\"orderId\":\"ORD-1001\"}",
                "find_orders", "{}",
                "find_products", "{\"query\":\"tent\"}",
                "shipping_quote", "{\"country\":\"Norway\",\"weightKg\":2}",
                "cancel_order", "{\"orderId\":\"ORD-1002\",\"reason\":\"found it cheaper\"}",
                "refund_order", "{\"orderId\":\"ORD-1005\",\"amountEuros\":12.5,\"reason\":\"scratched\"}",
                "change_address", "{\"orderId\":\"ORD-1002\",\"address\":\"Fjordveien 12, Bergen\"}");
        assertThat(valid).hasSize(Catalogue.PRECISE.size());
        for (ToolDef tool : Catalogue.PRECISE) assertThat(Arguments.problem(tool.schema(), valid.get(tool.name()))).as(tool.name()).isNull();
        assertThat(problem("find_orders", "{\"status\":\"SHIPPED\"}")).isNull();
        assertThat(problem("find_orders", "{\"status\":null}")).as("an optional argument sent as null is the same as left out").isNull();
        assertThat(problem("find_orders", "")).as("no arguments at all").isNull();
    }

    @Test
    void everyOrderToolPinsTheFormOfTheOrderIdAndFreeTextHasALength() {
        for (String tool : new String[]{"order_status", "cancel_order", "refund_order", "change_address"}) {
            assertThat(problem(tool, "{\"orderId\":\"1001\"}")).as(tool).contains("orderId does not have the expected form");
            assertThat(problem(tool, "{\"orderId\":\"ORD-1001; DROP\"}")).as(tool).contains("orderId");
        }
        String longText = "x".repeat(600);
        assertThat(problem("cancel_order", "{\"orderId\":\"ORD-1002\",\"reason\":\"" + longText + "\"}")).contains("reason must have at most");
        assertThat(problem("change_address", "{\"orderId\":\"ORD-1002\",\"address\":\"" + longText + "\"}")).contains("address must have at most");
        assertThat(problem("shipping_quote", "{\"country\":\"" + longText + "\",\"weightKg\":1}")).contains("country must have at most");
    }

    @Test
    void numbersThatDoNotFitAndNamesGivenTwiceAreRefused() {
        assertThat(problem("refund_order", "{\"orderId\":\"ORD-1005\",\"amountEuros\":" + "9".repeat(400) + ",\"reason\":\"x\"}")).contains("amountEuros must be a finite number");
        assertThat(problem("refund_order", "{\"orderId\":\"ORD-1005\",\"amountEuros\":1e999999,\"reason\":\"x\"}")).contains("amountEuros");
        assertThat(problem("order_status", "{\"orderId\":\"ORD-1001\",\"orderId\":\"ORD-1002\"}")).isEqualTo("The arguments must be one JSON object.");
        assertThat(Arguments.problem("{\"type\":\"object\",\"properties\":{\"n\":{\"type\":\"integer\"},\"b\":{\"type\":\"boolean\"},\"o\":{\"type\":\"object\"}}}",
                "{\"n\":1.5,\"b\":\"yes\",\"o\":{}}")).contains("n must be a whole number").contains("b must be true or false").contains("o has a type this check does not know");
        assertThat(Arguments.problem("{\"type\":\"object\",\"properties\":{\"n\":{\"type\":\"integer\"},\"b\":{\"type\":\"boolean\"}}}", "{\"n\":3,\"b\":false}")).isNull();
    }

    @Test
    void theIdentityOfACallIgnoresTheReasonTheSpacingAndTheOrderOfTheNames() {
        String a = Arguments.identity("{\"orderId\":\"ORD-1002\",\"amountEuros\":30,\"reason\":\"one\"}");
        assertThat(Arguments.identity("{ \"reason\":\"two\", \"amountEuros\" : 30, \"orderId\":\"ORD-1002\" }")).isEqualTo(a);
        assertThat(Arguments.identity("{\"orderId\":\"ORD-1002\",\"amountEuros\":31,\"reason\":\"one\"}")).isNotEqualTo(a);
        assertThat(Arguments.identity("not json")).isEqualTo("not json");
        assertThat(Arguments.identity(null)).isEmpty();
    }

    @Test
    void aMissingRequiredArgumentIsNamed() {
        assertThat(problem("order_status", "{}")).isEqualTo("orderId is missing.");
        assertThat(problem("order_status", "{\"orderId\":null}")).isEqualTo("orderId is missing.");
        assertThat(problem("shipping_quote", "{}")).contains("country is missing").contains("weightKg is missing");
    }

    @Test
    void anArgumentTheToolDoesNotHaveIsRefused() {
        assertThat(problem("order_status", "{\"orderId\":\"ORD-1001\",\"customerId\":\"C-2\"}")).as("the model cannot add a customer").isEqualTo("customerId is not an argument of this tool.");
    }

    @Test
    void theFormOfAValueIsChecked() {
        assertThat(problem("order_status", "{\"orderId\":\"1001\"}")).contains("orderId does not have the expected form").contains("ORD-1001");
        assertThat(problem("order_status", "{\"orderId\":\"ORD-1001; DROP TABLE orders\"}")).contains("expected form");
        assertThat(problem("order_status", "{\"orderId\":1001}")).isEqualTo("orderId must be text.");
        assertThat(problem("find_orders", "{\"status\":\"shipped\"}")).isEqualTo("status must be one of PROCESSING, SHIPPED, DELIVERED, CANCELLED.");
        assertThat(problem("find_products", "{\"query\":\"t\"}")).contains("at least 2 characters");
        assertThat(problem("find_products", "{\"query\":\"" + "t".repeat(41) + "\"}")).contains("at most 40 characters");
        assertThat(problem("cancel_order", "{\"orderId\":\"ORD-1002\",\"reason\":\"   \"}")).as("blanks do not count as a reason").contains("at least 3 characters");
    }

    @Test
    void numbersMustBeNumbersWithinTheirLimits() {
        assertThat(problem("shipping_quote", "{\"country\":\"Norway\",\"weightKg\":\"2 kg\"}")).isEqualTo("weightKg must be a number, not text.");
        assertThat(problem("shipping_quote", "{\"country\":\"Norway\",\"weightKg\":0}")).contains("at least 0.1");
        assertThat(problem("shipping_quote", "{\"country\":\"Norway\",\"weightKg\":31}")).contains("at most 30");
        assertThat(problem("refund_order", "{\"orderId\":\"ORD-1005\",\"amountEuros\":-5,\"reason\":\"test\"}")).as("a negative refund would be a charge").contains("at least 0.01");
        assertThat(problem("refund_order", "{\"orderId\":\"ORD-1005\",\"amountEuros\":1e12,\"reason\":\"test\"}")).contains("at most 10000");
    }

    @Test
    void textThatIsNotOneJsonObjectIsRefused() {
        for (String bad : new String[]{"order ORD-1001", "[\"ORD-1001\"]", "\"ORD-1001\"", "{\"orderId\":", "42"}) {
            assertThat(problem("order_status", bad)).as(bad).isEqualTo("The arguments must be one JSON object.");
            assertThat(Arguments.parse(bad)).as(bad).isNull();
        }
        assertThat(problem("find_products", "{\"query\":\"" + "x".repeat(Arguments.MAX_LENGTH) + "\"}")).isEqualTo("The arguments are longer than 2000 characters.");
        assertThat(Arguments.parse(null)).isNull();
    }

    @Test
    void everyProblemIsReportedAtOnceSoTheModelCanFixTheCallInOneGo() {
        assertThat(problem("refund_order", "{\"orderId\":\"5\",\"amountEuros\":\"ten\",\"note\":\"x\"}"))
                .contains("reason is missing").contains("orderId does not have the expected form").contains("amountEuros must be a number").contains("note is not an argument");
    }
}
