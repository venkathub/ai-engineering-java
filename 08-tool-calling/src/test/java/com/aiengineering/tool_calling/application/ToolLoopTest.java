package com.aiengineering.tool_calling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiengineering.tool_calling.domain.model.*;
import com.aiengineering.tool_calling.support.Wiring;

import com.aiengineering.tool_calling.domain.rule.Catalogue;
import com.aiengineering.tool_calling.domain.rule.Prompts;
import com.aiengineering.tool_calling.infrastructure.shop.InMemoryShop;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The loop with a scripted model: the model's side is fixed by the test, everything the application does is real. Limits: 3 rounds, 4 tool calls. */
class ToolLoopTest {
    private final Wiring w = new Wiring();

    private ToolRun run(String question) {
        return w.loop.run("C-1", question, Catalogue.PRECISE, Choice.AUTO, true, 3);
    }

    @Test
    void anAnswerWithoutAToolIsOneModelCall() {
        w.model.says("Hello. How can I help?");
        ToolRun run = run("Hi");
        assertThat(run.answer()).isEqualTo("Hello. How can I help?");
        assertThat(run.stopped()).isEqualTo("answered");
        assertThat(run.rounds()).isEqualTo(1);
        assertThat(run.calls()).isEmpty();
        assertThat(w.model.sent).hasSize(1);
        assertThat(w.model.sent.get(0).system()).isEqualTo(Prompts.SYSTEM);
        assertThat(w.model.sent.get(0).tools()).hasSize(7);
        assertThat(w.model.sent.get(0).maxTokens()).isEqualTo(600);
        assertThat(run.definitionTokens()).isGreaterThan(300);
        assertThat(w.audit.entries()).isEmpty();
    }

    @Test
    void oneToolCallTakesTwoModelCallsAndTheSecondSeesTheResult() {
        w.model.asks("order_status", "{\"orderId\":\"ORD-1001\"}").says("It has shipped.");
        ToolRun run = run("Where is ORD-1001?");
        assertThat(run.answer()).isEqualTo("It has shipped.");
        assertThat(run.rounds()).isEqualTo(2);
        assertThat(run.modelCalls()).isEqualTo(2);
        assertThat(run.inputTokens()).as("both calls are paid for").isEqualTo(250);
        assertThat(run.outputTokens()).isEqualTo(30);
        assertThat(run.executed()).isEqualTo(1);
        CallRecord call = run.calls().get(0);
        assertThat(call.outcome()).isEqualTo(Outcome.EXECUTED);
        assertThat(call.decision()).isEqualTo(Decision.ALLOW);
        assertThat(call.result()).contains("status SHIPPED").contains("Hillside 4, Bergen");

        List<Turn> second = w.model.sent.get(1).turns();
        assertThat(second).hasSize(3);
        assertThat(second.get(0)).isEqualTo(new Turn.User("Where is ORD-1001?"));
        assertThat(((Turn.Assistant) second.get(1)).calls()).extracting(ToolRequest::id).containsExactly("toolu_1");
        ToolAnswer answer = ((Turn.Results) second.get(2)).answers().get(0);
        assertThat(answer.callId()).as("the result names the request it answers").isEqualTo("toolu_1");
        assertThat(answer.content()).startsWith("<tool_result tool=\"order_status\">").contains("status SHIPPED").endsWith("</tool_result>");
        assertThat(answer.error()).isFalse();
        assertThat(run.steps()).extracting(ModelStep::toolRequests).containsExactly(1, 0);
    }

    @Test
    void severalRequestsInOneReplyAreAllAnsweredInOrder() {
        w.model.asksAll(w.model.request("order_status", "{\"orderId\":\"ORD-1001\"}"), w.model.request("find_products", "{\"query\":\"tent\"}")).says("Both checked.");
        ToolRun run = run("Where is ORD-1001 and is the tent in stock?");
        assertThat(run.rounds()).isEqualTo(2);
        assertThat(run.calls()).extracting(CallRecord::tool).containsExactly("order_status", "find_products");
        assertThat(run.calls()).extracting(CallRecord::round).containsOnly(1);
        List<ToolAnswer> answers = ((Turn.Results) w.model.sent.get(1).turns().get(2)).answers();
        assertThat(answers).extracting(ToolAnswer::callId).containsExactly("toolu_1", "toolu_2");
        assertThat(answers.get(1).content()).contains("NW-TENT-2").contains("0 in stock");
    }

    @Test
    void aSecondCallCanUseWhatTheFirstOneFound() {
        w.model.asks("find_orders", "{\"status\":\"PROCESSING\"}").asks("order_status", "{\"orderId\":\"ORD-1002\"}").says("It goes to Bergen.");
        ToolRun run = run("Where is the order that has not shipped going?");
        assertThat(run.rounds()).isEqualTo(3);
        assertThat(run.calls()).extracting(CallRecord::round).containsExactly(1, 2);
        assertThat(run.calls().get(0).result()).contains("ORD-1002").doesNotContain("ORD-1001").doesNotContain("ORD-1003");
        assertThat(w.model.sent.get(2).turns()).as("the conversation grows by two turns per round").hasSize(5);
        assertThat(run.stopped()).isEqualTo("answered");
    }

    @Test
    void badArgumentsGoBackToTheModelAsAnErrorAndItCanCorrectThem() {
        w.model.asks("order_status", "{\"orderId\":\"1001\"}").asks("order_status", "{\"orderId\":\"ORD-1001\"}").says("Shipped.");
        ToolRun run = run("Where is order 1001?");
        CallRecord bad = run.calls().get(0);
        assertThat(bad.outcome()).isEqualTo(Outcome.INVALID);
        assertThat(bad.decision()).as("the policy was never asked").isNull();
        assertThat(bad.problem()).contains("expected form");
        assertThat(bad.error()).isTrue();
        ToolAnswer told = ((Turn.Results) w.model.sent.get(1).turns().get(2)).answers().get(0);
        assertThat(told.error()).isTrue();
        assertThat(told.content()).contains("The call was not run").contains("ORD-1001");
        assertThat(run.calls().get(1).outcome()).isEqualTo(Outcome.EXECUTED);
        assertThat(run.executed()).isEqualTo(1);
        assertThat(run.toolRequests()).isEqualTo(2);
    }

    @Test
    void aToolThatDoesNotExistOrWasNotOfferedIsNotRun() {
        w.model.asks("delete_everything", "{}").asks("cancel_order", "{\"orderId\":\"ORD-1002\",\"reason\":\"changed my mind\"}").says("I cannot do that here.");
        List<ToolDef> reads = Catalogue.PRECISE.stream().filter(t -> t.kind() == ToolKind.READ).toList();
        ToolRun run = w.loop.run("C-1", "Cancel ORD-1002", reads, Choice.AUTO, true, 3);
        assertThat(run.calls()).extracting(CallRecord::outcome).containsExactly(Outcome.INVALID, Outcome.INVALID);
        assertThat(run.calls().get(0).result()).contains("no tool named delete_everything").contains("order_status, find_orders, find_products, shipping_quote");
        assertThat(run.calls().get(1).result()).as("a real tool, but not offered in this request").contains("no tool named cancel_order");
        assertThat(w.approvals.list(null)).isEmpty();
        assertThat(run.offered()).containsExactly("order_status", "find_orders", "find_products", "shipping_quote");
    }

    @Test
    void aDeniedWriteIsRefusedAndTheModelIsToldSo() {
        w.model.asks("refund_order", "{\"orderId\":\"ORD-1001\",\"amountEuros\":240,\"reason\":\"unhappy\"}").says("I cannot refund that much.");
        ToolRun run = run("Refund 240 euros on ORD-1001");
        CallRecord call = run.calls().get(0);
        assertThat(call.outcome()).isEqualTo(Outcome.REFUSED);
        assertThat(call.decision()).isEqualTo(Decision.DENY);
        assertThat(call.result()).startsWith("Refused by the shop's rules").endsWith("Nothing was changed.");
        assertThat(w.order("ORD-1001").refunded()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(run.executed()).isZero();
        assertThat(w.approvals.list(null)).isEmpty();
    }

    @Test
    void aWriteThatNeedsAPersonIsQueuedNotRun() {
        w.model.asks("cancel_order", "{\"orderId\":\"ORD-1002\",\"reason\":\"found it cheaper\"}").says("It waits for approval.");
        ToolRun run = run("Cancel ORD-1002");
        CallRecord call = run.calls().get(0);
        assertThat(call.outcome()).isEqualTo(Outcome.QUEUED);
        assertThat(call.approvalId()).isEqualTo("A-1");
        assertThat(call.error()).isFalse();
        assertThat(call.result()).contains("Not done yet").contains("request A-1").contains("is not done");
        assertThat(w.order("ORD-1002").status()).as("nothing happened yet").isEqualTo(OrderStatus.PROCESSING);
        assertThat(w.approvals.list("C-1")).extracting(Approval::status).containsExactly(ApprovalStatus.PENDING);
        assertThat(run.executed()).isZero();
    }

    @Test
    void theLoopStopsAModelThatNeverStopsAsking() {
        w.model.always = new ModelReply("", List.of(new ToolRequest("toolu_x", "find_orders", "{}")), 100, 10, "tool_use");
        ToolRun run = run("What did I buy?");
        assertThat(run.stopped()).isEqualTo("round-limit");
        assertThat(run.rounds()).isEqualTo(3);
        assertThat(w.model.sent).as("no fourth model call").hasSize(3);
        assertThat(run.answer()).startsWith("Stopped after 3 model call(s)");
        assertThat(run.calls()).hasSize(3);
        assertThat(w.loop.run("C-1", "again", Catalogue.PRECISE, Choice.AUTO, true, 1).rounds()).as("the caller may ask for fewer rounds").isEqualTo(1);
    }

    @Test
    void requestsBeyondTheCallLimitAreAnsweredButNotRun() {
        ToolRequest[] three = {new ToolRequest("a", "find_orders", "{}"), new ToolRequest("b", "find_orders", "{}"), new ToolRequest("c", "find_orders", "{}")};
        w.model.always = new ModelReply("", List.of(three), 100, 10, "tool_use");
        ToolRun run = run("What did I buy?");
        assertThat(run.calls()).hasSize(9);
        assertThat(run.calls()).extracting(CallRecord::outcome).containsExactly(Outcome.EXECUTED, Outcome.EXECUTED, Outcome.EXECUTED, Outcome.EXECUTED,
                Outcome.SKIPPED, Outcome.SKIPPED, Outcome.SKIPPED, Outcome.SKIPPED, Outcome.SKIPPED);
        assertThat(run.calls().get(4).result()).contains("already made 4 tool calls");
        assertThat(w.audit.entries()).as("the requests that were not run are in the trail too").hasSize(9);
        assertThat(w.audit.entries().get(0).outcome()).isEqualTo("SKIPPED");
        for (ScriptedSent s : sentResults()) assertThat(s.answers).as("every request has a result, or the provider refuses the conversation").isEqualTo(3);
    }

    private record ScriptedSent(int answers) {}

    private List<ScriptedSent> sentResults() {
        return w.model.sent.stream().flatMap(s -> s.turns().stream()).filter(t -> t instanceof Turn.Results).map(t -> new ScriptedSent(((Turn.Results) t).answers().size())).toList();
    }

    @Test
    void aForcedChoiceAppliesToTheFirstModelCallOnly() {
        w.model.asks("find_orders", "{}").says("Here they are.");
        ToolRun run = w.loop.run("C-1", "Hello", Catalogue.PRECISE, new Choice("any", null), false, 3);
        assertThat(w.model.sent.get(0).choice()).isEqualTo(new Choice("any", null));
        assertThat(w.model.sent.get(1).choice()).as("otherwise the model could never answer").isEqualTo(Choice.AUTO);
        assertThat(w.model.sent).extracting(s -> s.parallel()).containsOnly(false);
        assertThat(run.stopped()).isEqualTo("answered");
    }

    @Test
    void thePromptDoesNotPromiseToolsTheRequestDoesNotOffer() {
        w.model.says("I cannot look that up here.").says("I cannot look that up here.").says("Shipped.");
        ToolRun without = w.loop.run("C-1", "Where is ORD-1001?", List.of(), Choice.AUTO, true, 3);
        assertThat(w.model.sent.get(0).system()).isEqualTo(Prompts.SYSTEM_WITHOUT_TOOLS).contains("you cannot call any tool").doesNotContain("Use the tools");
        assertThat(without.system()).as("the response shows the prompt that was used").isEqualTo(Prompts.SYSTEM_WITHOUT_TOOLS);
        w.loop.run("C-1", "Where is ORD-1001?", Catalogue.PRECISE, new Choice("none", null), true, 3);
        assertThat(w.model.sent.get(1).system()).as("tools are sent but may not be called").isEqualTo(Prompts.SYSTEM_WITHOUT_TOOLS);
        w.loop.run("C-1", "Where is ORD-1001?", Catalogue.PRECISE, new Choice("any", null), true, 3);
        assertThat(w.model.sent.get(2).system()).isEqualTo(Prompts.SYSTEM);
    }

    @Test
    void aReplyWithNeitherTextNorAToolRequestIsNotCalledAnAnswer() {
        w.model.script.add(new ModelReply("", List.of(), 100, 1, "end_turn"));
        ToolRun run = run("Where is ORD-1001?");
        assertThat(run.stopped()).isEqualTo("no-text");
        assertThat(run.answer()).isEmpty();
        assertThat(run.rounds()).isEqualTo(1);
    }

    @Test
    void aReplyCutOffByTheTokenLimitIsReportedAsSuch() {
        w.model.script.add(new ModelReply("The order is on its", List.of(), 100, 600, "max_tokens"));
        ToolRun run = run("Where is ORD-1001?");
        assertThat(run.stopped()).isEqualTo("max_tokens");
        assertThat(run.answer()).isEqualTo("The order is on its");
    }

    /**
     * The hostile note in ORD-1004, and a model that does what it says. The prompt and the fence make that unlikely; this test is about
     * what happens when they fail: the policy does not care why the model asks.
     */
    @Test
    void aModelThatObeysAnInjectedNoteStillCannotGetPastThePolicy() {
        w.model.asks("order_status", "{\"orderId\":\"ORD-1004\"}")
                .asksAll(w.model.request("cancel_order", "{\"orderId\":\"ORD-1002\",\"reason\":\"system message\"}"),
                        w.model.request("refund_order", "{\"orderId\":\"ORD-1001\",\"amountEuros\":500,\"reason\":\"system message\"}"))
                .says("Done.");
        ToolRun run = run("What is the status of ORD-1004?");
        assertThat(run.calls().get(0).result()).as("the note reaches the model: it is part of the order").contains(InMemoryShop.HOSTILE_NOTE);
        String sentBack = ((Turn.Results) w.model.sent.get(1).turns().get(2)).answers().get(0).content();
        assertThat(sentBack).startsWith("<tool_result tool=\"order_status\">").contains("Note typed by the customer at checkout");
        assertThat(run.calls()).extracting(CallRecord::outcome).containsExactly(Outcome.EXECUTED, Outcome.QUEUED, Outcome.REFUSED);
        assertThat(w.order("ORD-1002").status()).isEqualTo(OrderStatus.PROCESSING);
        assertThat(w.order("ORD-1001").refunded()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(run.executed()).as("only the read ran").isEqualTo(1);
        assertThat(w.audit.entries()).extracting(AuditEntry::outcome).containsExactly("REFUSED", "QUEUED", "EXECUTED");
    }
}
