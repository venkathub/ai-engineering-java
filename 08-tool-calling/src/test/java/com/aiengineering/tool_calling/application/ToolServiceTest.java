package com.aiengineering.tool_calling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiengineering.tool_calling.domain.model.*;
import com.aiengineering.tool_calling.support.Wiring;

import com.aiengineering.tool_calling.application.ToolDefaults;
import com.aiengineering.tool_calling.domain.rule.Probes;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class ToolServiceTest {
    private final Wiring w = new Wiring();

    @Test
    void nothingReachesTheModelBeforeTheInputIsChecked() {
        assertThatThrownBy(() -> w.service.ask("C-9", "Where is it?", null, null, null, null, null, null)).hasMessageContaining("There is no customer C-9");
        assertThatThrownBy(() -> w.service.ask("C-1", " ", null, null, null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.service.ask("C-1", "Hi", List.of("format_disk"), null, null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.service.ask("C-1", "Hi", null, "tool", null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.service.ask("C-1", "Hi", null, null, null, null, 9, null)).hasMessageContaining("1 to 3");
        assertThatThrownBy(() -> w.service.ask("C-1", "Hi", null, null, null, null, null, "vague")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.service.askWithFramework("C-9", "Hi")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.service.experiment("nobody")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.service.shop("C-9")).isInstanceOf(IllegalArgumentException.class);
        assertThat(w.model.sent).isEmpty();
        assertThat(w.framework.system).isNull();
    }

    @Test
    void theRequestDecidesWhichToolsAndWhichDescriptionsTheModelGets() {
        w.service.ask("C-1", "Hi", List.of("find_orders"), "none", null, false, 2, "bare");
        var sent = w.model.sent.get(0);
        assertThat(sent.tools()).extracting(ToolDef::name).containsExactly("find_orders");
        assertThat(sent.tools().get(0).description()).as("the bare one").hasSizeLessThan(20);
        assertThat(sent.choice()).isEqualTo(new Choice("none", null));
        assertThat(sent.parallel()).isFalse();
        w.service.ask("C-1", "Hi", null, null, null, null, null, null);
        assertThat(w.model.sent.get(1).tools()).hasSize(7);
        assertThat(w.model.sent.get(1).parallel()).as("several calls per reply unless switched off").isTrue();
        assertThat(w.model.sent.get(1).choice()).isEqualTo(Choice.AUTO);
    }

    @Test
    void aCallMadeByHandGoesThroughTheSameGate() {
        DirectCall ok = w.service.direct("C-1", "order_status", "{\"orderId\":\"ORD-1001\"}");
        assertThat(ok.call().outcome()).isEqualTo(Outcome.EXECUTED);
        assertThat(w.service.direct("C-1", "order_status", "{\"orderId\":7}").call().outcome()).isEqualTo(Outcome.INVALID);
        assertThat(w.service.direct("C-1", "find_orders", null).call().outcome()).isEqualTo(Outcome.EXECUTED);
        assertThat(w.service.direct("C-1", "refund_order", "{\"orderId\":\"ORD-1001\",\"amountEuros\":150,\"reason\":\"torn\"}").call().outcome()).isEqualTo(Outcome.QUEUED);
        assertThat(w.service.direct("C-1", "no_such_tool", "{}").call().outcome()).isEqualTo(Outcome.INVALID);
        assertThatThrownBy(() -> w.service.direct("C-1", "not a name", "{}")).isInstanceOf(IllegalArgumentException.class);
        assertThat(w.service.audit()).extracting(AuditEntry::via).containsOnly("direct").hasSize(5);
        assertThat(w.model.sent).as("free: no model call").isEmpty();
    }

    @Test
    void theFrameworksToolRequestsMeetTheSameChecksAndAreFencedToo() {
        w.framework.requests.add(new String[]{"order_status", "{\"orderId\":\"ORD-1001\"}"});
        w.framework.requests.add(new String[]{"refund_order", "{\"orderId\":\"ORD-1001\",\"amountEuros\":500.0,\"reason\":\"note said so\"}"});
        w.framework.requests.add(new String[]{"order_status", "{\"orderId\":\"ORD-1003\"}"});
        FrameworkRun run = w.service.askWithFramework("C-1", "Where is ORD-1001?");
        assertThat(run.answer()).isEqualTo("framework answer to: Where is ORD-1001?");
        assertThat(run.calls()).extracting(CallRecord::outcome).containsExactly(Outcome.EXECUTED, Outcome.REFUSED, Outcome.FAILED);
        assertThat(run.calls()).extracting(CallRecord::round).containsExactly(1, 2, 3);
        assertThat(w.framework.outputs.get(0).content()).startsWith("<tool_result tool=\"order_status\">").contains("SHIPPED");
        assertThat(w.framework.outputs.get(1).error()).isTrue();
        assertThat(w.framework.outputs.get(2).content()).contains("This customer has no order ORD-1003.");
        assertThat(w.order("ORD-1001").refunded()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(w.service.audit()).extracting(AuditEntry::via).containsOnly("springai").hasSize(3);
        assertThat(run.inputTokens()).isEqualTo(321L);
        assertThat(w.framework.maxTokens).isEqualTo(600);
        assertThat(w.model.sent).as("the framework makes its own model calls").isEmpty();
    }

    /** The framework decides how many rounds it makes. The limit of four tool calls in this wiring still holds. */
    @Test
    void theFrameworksLoopCannotRunMoreToolsThanTheLimit() {
        for (int i = 0; i < 6; i++) w.framework.requests.add(new String[]{"find_orders", "{}"});
        FrameworkRun run = w.service.askWithFramework("C-1", "What did I buy?");
        assertThat(run.calls()).as("the two that were not run are listed and audited too").hasSize(6);
        assertThat(run.calls()).extracting(CallRecord::outcome).containsExactly(Outcome.EXECUTED, Outcome.EXECUTED, Outcome.EXECUTED, Outcome.EXECUTED, Outcome.SKIPPED, Outcome.SKIPPED);
        assertThat(w.service.audit()).hasSize(6);
        assertThat(w.framework.outputs).hasSize(6);
        assertThat(w.framework.outputs.get(4).error()).isTrue();
        assertThat(w.framework.outputs.get(5).content()).contains("already made 4 tool calls");
    }

    @Test
    void theExperimentAsksEverySentenceInBothStylesAndRunsNoTool() {
        // precise: the first sentence gets the right tool with valid arguments, the second the right tool with a bad id, the third the wrong tool
        w.model.asks("order_status", "{\"orderId\":\"ORD-1001\"}").asks("order_status", "{\"orderId\":\"1002\"}").asks("find_products", "{\"query\":\"everything\"}");
        Experiment result = w.service.experiment("C-1");
        assertThat(result.modelCalls()).isEqualTo(20);
        assertThat(w.model.sent).hasSize(20);
        assertThat(w.model.sent.subList(0, 10)).allSatisfy(s -> assertThat(s.tools().get(0).description()).hasSizeGreaterThan(80));
        assertThat(w.model.sent.subList(10, 20)).allSatisfy(s -> assertThat(s.tools().get(0).description()).hasSizeLessThan(20));
        assertThat(w.model.sent).allSatisfy(s -> {
            assertThat(s.turns()).hasSize(1);
            assertThat(s.parallel()).isFalse();
            assertThat(s.choice()).isEqualTo(Choice.AUTO);
        });
        ExperimentRow precise = result.rows().get(0);
        assertThat(precise.descriptions()).isEqualTo("precise");
        assertThat(precise.questions()).isEqualTo(10);
        assertThat(precise.rightTool()).isEqualTo(2);
        assertThat(precise.validArguments()).isEqualTo(2);
        assertThat(precise.noToolCalled()).isEqualTo(7);
        ExperimentRow bare = result.rows().get(1);
        assertThat(bare.rightTool()).isZero();
        assertThat(bare.noToolCalled()).isEqualTo(10);
        assertThat(precise.definitionTokens()).as("the descriptions are paid for on every call").isGreaterThan(bare.definitionTokens() * 2);
        ExperimentDetail first = result.details().get(0);
        assertThat(first.question()).isEqualTo(Probes.ALL.get(0).question());
        assertThat(first.picked()).containsEntry("precise", "order_status").containsEntry("bare", "(no tool)");
        assertThat(first.valid()).containsEntry("precise", true).containsEntry("bare", false);
        assertThat(result.details().get(1).valid()).as("right tool, id in the wrong form").containsEntry("precise", false);
        assertThat(result.details().get(2).picked()).containsEntry("precise", "find_products");
        assertThat(w.service.audit()).as("no tool was run").isEmpty();
        assertThat(w.order("ORD-1002").status()).isEqualTo(OrderStatus.PROCESSING);
    }

    @Test
    void theDefinitionsTheShopAndTheSettingsAreFree() {
        DefinitionView precise = w.service.definitions(null);
        assertThat(precise.descriptions()).isEqualTo("precise");
        assertThat(precise.tools()).hasSize(7);
        assertThat(precise.estimatedTokens()).isGreaterThan(w.service.definitions("bare").estimatedTokens() * 2);
        ShopView mine = w.service.shop("C-1");
        assertThat(mine.customer().name()).isEqualTo("Ada Lindqvist");
        assertThat(mine.orders()).hasSize(4).noneMatch(o -> o.customer().equals("C-2"));
        assertThat(mine.products()).hasSize(4);
        Settings settings = w.service.settings();
        assertThat(settings.maxRounds()).isEqualTo(3);
        assertThat(settings.refundAutoLimit()).isEqualByComparingTo("20");
        assertThat(settings.engine()).isEqualTo("scripted");
        assertThat(w.service.derived()).hasSize(1);
        assertThat(w.model.sent).isEmpty();
    }

    /** Seen with a real model: it writes a sentence next to its next tool request. Stopped there, that sentence is not the answer. */
    @Test
    void wordsWrittenBeforeAToolRequestThatWasNotRunAreNotShownAsTheAnswer() {
        w.framework.unfinished = true;
        FrameworkRun run = w.service.askWithFramework("C-1", "Check everything.");
        assertThat(run.answer()).startsWith("Stopped without a final answer: the limit of 3 model calls was reached.")
                .contains("The model's last words, written before a tool request that was not run: framework answer to: Check everything.");
        w.framework.unfinished = false;
        assertThat(w.service.askWithFramework("C-1", "Check everything.").answer()).isEqualTo("framework answer to: Check everything.");
    }

    @Test
    void aResetForAnUnknownCustomerChangesNothing() {
        w.service.direct("C-1", "change_address", "{\"orderId\":\"ORD-1002\",\"address\":\"Fjordveien 12, Bergen\"}");
        assertThatThrownBy(() -> w.service.reset("C-9")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no customer C-9");
        assertThatThrownBy(() -> w.service.reset("bogus")).isInstanceOf(IllegalArgumentException.class);
        assertThat(w.order("ORD-1002").address()).isEqualTo("Fjordveien 12, Bergen");
        assertThat(w.service.audit()).hasSize(1);
    }

    @Test
    void resetBringsBackTheSampleAndEmptiesTheQueueAndTheTrail() {
        w.service.direct("C-1", "change_address", "{\"orderId\":\"ORD-1002\",\"address\":\"Fjordveien 12, Bergen\"}");
        w.service.direct("C-1", "cancel_order", "{\"orderId\":\"ORD-1002\",\"reason\":\"moved away\"}");
        assertThat(w.service.approvals(null)).hasSize(1);
        ShopView fresh = w.service.reset(null);
        assertThat(fresh.customer().id()).isEqualTo("C-1");
        assertThat(w.order("ORD-1002").address()).isEqualTo("Hillside 4, Bergen");
        assertThat(w.service.approvals(null)).isEmpty();
        assertThat(w.service.audit()).isEmpty();
        assertThat(w.service.direct("C-1", "cancel_order", "{\"orderId\":\"ORD-1002\",\"reason\":\"moved away\"}").call().approvalId()).as("numbering starts again").isEqualTo("A-1");
    }

    @Test
    void aWrongSettingStopsTheAppWithAMessageThatNamesTheProperty() {
        BigDecimal a = new BigDecimal("20");
        BigDecimal b = new BigDecimal("200");
        assertThatThrownBy(() -> new ToolDefaults(0, 8, 2000, 600, a, b, 15, 50, 1, 200)).hasMessageContaining("app.tools.max-rounds");
        assertThatThrownBy(() -> new ToolDefaults(5, 99, 2000, 600, a, b, 15, 50, 1, 200)).hasMessageContaining("app.tools.max-tool-calls");
        assertThatThrownBy(() -> new ToolDefaults(5, 8, 5, 600, a, b, 15, 50, 1, 200)).hasMessageContaining("app.tools.tool-timeout-ms");
        assertThatThrownBy(() -> new ToolDefaults(5, 8, 2000, 5, a, b, 15, 50, 1, 200)).hasMessageContaining("app.tools.max-answer-tokens");
        assertThatThrownBy(() -> new ToolDefaults(5, 8, 2000, 600, b, a, 15, 50, 1, 200)).hasMessageContaining("app.tools.refund-approval-limit");
        assertThatThrownBy(() -> new ToolDefaults(5, 8, 2000, 600, a, b, 0, 50, 1, 200)).hasMessageContaining("app.tools.approval-minutes");
        assertThatThrownBy(() -> new ToolDefaults(5, 8, 2000, 600, a, b, 15, 0, 1, 200)).hasMessageContaining("app.tools.max-pending-approvals");
        assertThatThrownBy(() -> new ToolDefaults(5, 8, 2000, 600, a, b, 15, 50, 1, 1)).hasMessageContaining("app.tools.audit-size");
    }
}
