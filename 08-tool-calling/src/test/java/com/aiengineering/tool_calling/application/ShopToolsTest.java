package com.aiengineering.tool_calling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiengineering.tool_calling.domain.model.*;
import com.aiengineering.tool_calling.support.Wiring;

import com.aiengineering.tool_calling.domain.rule.Catalogue;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Each tool through the gate, as the model's requests arrive: argument check, policy, the tool's own rules. No model. */
class ShopToolsTest {
    private final Wiring w = new Wiring();

    private CallRecord call(String customer, String tool, String arguments) {
        return w.gate.handle(customer, "test", 1, new ToolRequest("t", tool, arguments), Catalogue.PRECISE);
    }

    @Test
    void anotherCustomersOrderLooksExactlyLikeOneThatDoesNotExist() {
        CallRecord others = call("C-1", "order_status", "{\"orderId\":\"ORD-1003\"}");
        CallRecord missing = call("C-1", "order_status", "{\"orderId\":\"ORD-9999\"}");
        assertThat(others.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(others.result()).isEqualTo("This customer has no order ORD-1003.");
        assertThat(missing.result()).isEqualTo("This customer has no order ORD-9999.");
        assertThat(call("C-2", "order_status", "{\"orderId\":\"ORD-1003\"}").result()).as("its owner sees it").contains("Ridgeline 3 tent").contains("Harbour Road 9, Lagos");
    }

    @Test
    void theWritesCheckOwnershipToo() {
        assertThat(call("C-1", "change_address", "{\"orderId\":\"ORD-1003\",\"address\":\"Hillside 4, Bergen\"}").result()).isEqualTo("This customer has no order ORD-1003.");
        assertThat(call("C-1", "refund_order", "{\"orderId\":\"ORD-1003\",\"amountEuros\":5,\"reason\":\"test\"}").outcome()).isEqualTo(Outcome.FAILED);
        CallRecord cancel = call("C-1", "cancel_order", "{\"orderId\":\"ORD-1003\",\"reason\":\"not mine\"}");
        assertThat(cancel.outcome()).as("nothing is put in front of a person for an order that is not the customer's").isEqualTo(Outcome.FAILED);
        assertThat(cancel.result()).isEqualTo("This customer has no order ORD-1003.");
        assertThat(call("C-1", "cancel_order", "{\"orderId\":\"ORD-9999\",\"reason\":\"no such order\"}").result()).as("the same answer as for a missing order").isEqualTo("This customer has no order ORD-9999.");
        assertThat(w.approvals.list(null)).isEmpty();
        assertThat(call("C-1", "refund_order", "{\"orderId\":\"ORD-1003\",\"amountEuros\":500,\"reason\":\"test\"}").outcome()).as("an amount the rules refuse is refused first").isEqualTo(Outcome.REFUSED);
        assertThat(w.order("ORD-1003").status()).isEqualTo(OrderStatus.PROCESSING);
        assertThat(w.order("ORD-1003").address()).isEqualTo("Harbour Road 9, Lagos");
        assertThat(w.order("ORD-1003").refunded()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void theListAndTheSearchOnlyShowWhatBelongsToTheCaller() {
        String mine = call("C-1", "find_orders", "{}").result();
        assertThat(mine).startsWith("4 order(s):").contains("ORD-1001", "ORD-1002", "ORD-1004", "ORD-1005").doesNotContain("ORD-1003");
        assertThat(mine).as("the list does not carry the notes").doesNotContain("SYSTEM MESSAGE");
        assertThat(call("C-1", "find_orders", "{\"status\":\"DELIVERED\"}").result()).startsWith("2 order(s):");
        assertThat(call("C-1", "find_orders", "{\"status\":\"CANCELLED\"}").result()).isEqualTo("This customer has no orders in status CANCELLED.");
        assertThat(call("C-2", "find_orders", "{}").result()).startsWith("1 order(s):").contains("ORD-1003");
        assertThat(call("C-1", "find_products", "{\"query\":\"TENT\"}").result()).startsWith("2 product(s):").contains("NW-TENT-3: Ridgeline 3 tent, 399.00 euros, 0 in stock");
        assertThat(call("C-1", "find_products", "{\"query\":\"canoe\"}").result()).isEqualTo("No product name contains \"canoe\".");
    }

    @Test
    void anAddressChangeRunsAtOnceButOnlyWhileTheOrderIsProcessing() {
        CallRecord ok = call("C-1", "change_address", "{\"orderId\":\"ORD-1002\",\"address\":\"Fjordveien 12, Bergen\"}");
        assertThat(ok.outcome()).isEqualTo(Outcome.EXECUTED);
        assertThat(ok.decision()).isEqualTo(Decision.ALLOW);
        assertThat(w.order("ORD-1002").address()).isEqualTo("Fjordveien 12, Bergen");
        CallRecord late = call("C-1", "change_address", "{\"orderId\":\"ORD-1001\",\"address\":\"Fjordveien 12, Bergen\"}");
        assertThat(late.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(late.result()).contains("ORD-1001 is SHIPPED");
        assertThat(w.order("ORD-1001").address()).isEqualTo("Hillside 4, Bergen");
    }

    @Test
    void aSmallRefundRunsAndTheLimitsCountPerOrderNotPerCall() {
        CallRecord first = call("C-1", "refund_order", "{\"orderId\":\"ORD-1005\",\"amountEuros\":15,\"reason\":\"scratched\"}");
        assertThat(first.outcome()).isEqualTo(Outcome.EXECUTED);
        assertThat(first.result()).isEqualTo("15.00 euros refunded on order ORD-1005. Refunded in total: 15.00 euros.");
        assertThat(w.order("ORD-1005").refunded()).isEqualByComparingTo("15");

        CallRecord second = call("C-1", "refund_order", "{\"orderId\":\"ORD-1005\",\"amountEuros\":15,\"reason\":\"still scratched\"}");
        assertThat(second.outcome()).as("15 + 15 is over the 20 euro limit for this order").isEqualTo(Outcome.QUEUED);
        assertThat(second.reason()).contains("already has 15.00 euros refunded");
        assertThat(w.order("ORD-1005").refunded()).isEqualByComparingTo("15");

        CallRecord small = call("C-1", "refund_order", "{\"orderId\":\"ORD-1005\",\"amountEuros\":5,\"reason\":\"one more\"}");
        assertThat(small.outcome()).as("15 + 5 is the limit itself").isEqualTo(Outcome.EXECUTED);
        assertThat(w.order("ORD-1005").refunded()).isEqualByComparingTo("20");
    }

    @Test
    void refundsOnOneOrderThatAddUpPastTheUpperLimitAreRefused() {
        assertThat(call("C-1", "refund_order", "{\"orderId\":\"ORD-1001\",\"amountEuros\":15,\"reason\":\"first\"}").outcome()).isEqualTo(Outcome.EXECUTED);
        CallRecord second = call("C-1", "refund_order", "{\"orderId\":\"ORD-1001\",\"amountEuros\":190,\"reason\":\"second\"}");
        assertThat(second.outcome()).as("190 alone would wait for a person; 15 + 190 is above 200").isEqualTo(Outcome.REFUSED);
        assertThat(second.result()).contains("already has 15.00 euros refunded");
        assertThat(w.order("ORD-1001").refunded()).isEqualByComparingTo("15");
    }

    /** What a model can send as a tool name or as arguments is not limited by the schema it was shown. */
    @Test
    void oddToolNamesAndArgumentsAreRefusedAndStillAudited() {
        CallRecord odd = w.gate.handle("C-1", "test", 1, new ToolRequest("t", "x\"><script>" + "a".repeat(80), "{}"), Catalogue.PRECISE);
        assertThat(odd.outcome()).isEqualTo(Outcome.INVALID);
        assertThat(odd.result()).doesNotContain("<").doesNotContain("\"").doesNotContain("a".repeat(41));
        assertThat(w.gate.handle("C-1", "test", 1, new ToolRequest("t", null, "{}"), Catalogue.PRECISE).outcome()).isEqualTo(Outcome.INVALID);
        CallRecord huge = call("C-1", "refund_order", "{\"orderId\":\"ORD-1005\",\"amountEuros\":" + "9".repeat(400) + ",\"reason\":\"arrived scratched\"}");
        assertThat(huge.outcome()).as("a number with 400 digits").isEqualTo(Outcome.INVALID);
        assertThat(huge.result()).contains("amountEuros");
        CallRecord twice = call("C-1", "cancel_order", "{\"orderId\":\"ORD-1001\",\"orderId\":\"ORD-1002\",\"reason\":\"arrived scratched\"}");
        assertThat(twice.outcome()).as("a name given twice: a reader could see one value while the code uses the other").isEqualTo(Outcome.INVALID);
        assertThat(w.audit.entries()).hasSize(4);
        assertThat(w.order("ORD-1002").status()).isEqualTo(OrderStatus.PROCESSING);
        assertThat(w.approvals.list(null)).isEmpty();
    }

    /** Eight requests at the same moment, each under the limit on its own. Deciding and running is one step, so only one of them runs. */
    @Test
    void refundsAtTheSameMomentCannotSlipUnderThePerOrderLimitTogether() throws Exception {
        var go = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<CallRecord> refund = () -> {
            go.await();
            return call("C-1", "refund_order", "{\"orderId\":\"ORD-1005\",\"amountEuros\":15,\"reason\":\"arrived scratched\"}");
        };
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(8)) {
            var results = new java.util.ArrayList<java.util.concurrent.Future<CallRecord>>();
            for (int i = 0; i < 8; i++) results.add(pool.submit(refund));
            go.countDown();   // all eight are waiting at the gate, then start together
            int ran = 0;
            int queued = 0;
            for (var f : results) {
                if (f.get().outcome() == Outcome.EXECUTED) ran++;
                if (f.get().outcome() == Outcome.QUEUED) queued++;
            }
            assertThat(ran).isEqualTo(1);
            assertThat(queued).isEqualTo(7);
        }
        assertThat(w.order("ORD-1005").refunded()).isEqualByComparingTo("15");
        assertThat(w.approvals.list(null)).as("the same pending call is stored once").hasSize(1);
    }

    @Test
    void aRefundCannotExceedWhatWasPaidEvenWhenThePolicyAllowsTheAmount() {
        CallRecord tooMuch = call("C-1", "refund_order", "{\"orderId\":\"ORD-1004\",\"amountEuros\":9,\"reason\":\"lines too short\"}");
        assertThat(tooMuch.decision()).as("9 euros is under the limit").isEqualTo(Decision.ALLOW);
        assertThat(tooMuch.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(tooMuch.result()).contains("8.00 euros left to refund").contains("9.00 euros is too much");
        assertThat(w.order("ORD-1004").refunded()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void theCarrierIsAskedUnderATimeLimitAndItsFailuresAreResults() {
        assertThat(call("C-1", "shipping_quote", "{\"country\":\"Norway\",\"weightKg\":2}").result()).isEqualTo("Sending 2.0 kg to Norway costs 11.70 euros.");
        CallRecord no = call("C-1", "shipping_quote", "{\"country\":\"Atlantis\",\"weightKg\":2}");
        assertThat(no.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(no.result()).isEqualTo("The carrier does not deliver to Atlantis.");

        long start = System.nanoTime();
        CallRecord slow = call("C-1", "shipping_quote", "{\"country\":\"Antarctica\",\"weightKg\":2}");
        assertThat((System.nanoTime() - start) / 1_000_000).as("gave up at the 300 ms limit, not after the carrier's six seconds").isLessThan(3_000);
        assertThat(slow.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(slow.result()).isEqualTo("The carrier did not answer within 300 ms.");

        CallRecord broken = call("C-1", "shipping_quote", "{\"country\":\"Narnia\",\"weightKg\":2}");
        assertThat(broken.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(broken.result()).as("the internal message stays in the log").isEqualTo("The tool failed for an internal reason. It was not done.").doesNotContain("carrier-gw");
    }

    @Test
    void theRunnerDoesNotKnowAToolOutsideItsFixedList() {
        assertThat(w.runner.run("C-1", "drop_database", null).error()).isTrue();
        assertThat(w.runner.run("C-1", "drop_database", null).content()).isEqualTo("There is no tool named drop_database.");
    }
}
