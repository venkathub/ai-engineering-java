package com.aiengineering.tool_calling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiengineering.tool_calling.domain.model.*;
import com.aiengineering.tool_calling.support.Wiring;

import com.aiengineering.tool_calling.application.AuditTrail;
import com.aiengineering.tool_calling.domain.rule.Catalogue;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class ApprovalTest {
    private final Wiring w = new Wiring();

    private CallRecord cancel(String order, String reason) {
        return w.gate.handle("C-1", "test", 1, new ToolRequest("t", "cancel_order", "{\"orderId\":\"" + order + "\",\"reason\":\"" + reason + "\"}"), Catalogue.PRECISE);
    }

    @Test
    void approvingRunsTheStoredCallExactlyOnce() {
        String id = cancel("ORD-1002", "found it cheaper").approvalId();
        Approval decided = w.service.approve(id);
        assertThat(decided.status()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(decided.result()).isEqualTo("Order ORD-1002 is now CANCELLED.");
        assertThat(decided.decidedAt()).isNotNull();
        assertThat(w.order("ORD-1002").status()).isEqualTo(OrderStatus.CANCELLED);
        assertThatThrownBy(() -> w.service.approve(id)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("is APPROVED, so it cannot be decided again");
        assertThatThrownBy(() -> w.service.reject(id)).isInstanceOf(IllegalArgumentException.class);
        assertThat(w.audit.entries()).extracting(AuditEntry::via).containsExactly("approval A-1", "test");
        assertThat(w.audit.entries().get(0).decision()).isEqualTo("APPROVED");
        assertThat(w.audit.entries().get(0).outcome()).isEqualTo("EXECUTED");
    }

    @Test
    void twoApprovalsAtTheSameMomentRunTheCallOnce() throws Exception {
        String id = cancel("ORD-1002", "found it cheaper").approvalId();
        Callable<Boolean> approve = () -> {
            try {
                w.service.approve(id);
                return true;
            } catch (IllegalArgumentException alreadyDecided) {
                return false;
            }
        };
        CountDownLatch go = new CountDownLatch(1);
        Callable<Boolean> together = () -> {
            go.await();
            return approve.call();
        };
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Future<Boolean>> results = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++) results.add(pool.submit(together));
            go.countDown();   // all eight are waiting at the gate, then start together
            long succeeded = 0;
            for (Future<Boolean> f : results) if (f.get()) succeeded++;
            assertThat(succeeded).isEqualTo(1);
        }
        assertThat(w.audit.entries().stream().filter(e -> e.via().startsWith("approval"))).hasSize(1);
    }

    @Test
    void rejectingChangesNothingAndClosesTheRequest() {
        String id = cancel("ORD-1002", "found it cheaper").approvalId();
        Approval rejected = w.service.reject(id);
        assertThat(rejected.status()).isEqualTo(ApprovalStatus.REJECTED);
        assertThat(w.order("ORD-1002").status()).isEqualTo(OrderStatus.PROCESSING);
        assertThatThrownBy(() -> w.service.approve(id)).hasMessageContaining("REJECTED");
        assertThat(w.audit.entries().get(0).decision()).isEqualTo("REJECTED");
    }

    @Test
    void aRequestNobodyDecidedExpires() {
        String id = cancel("ORD-1002", "found it cheaper").approvalId();
        w.clock.forward(Duration.ofMinutes(14));
        assertThat(w.approvals.list("C-1").get(0).status()).isEqualTo(ApprovalStatus.PENDING);
        w.clock.forward(Duration.ofMinutes(2));
        assertThat(w.approvals.list("C-1").get(0).status()).isEqualTo(ApprovalStatus.EXPIRED);
        assertThatThrownBy(() -> w.service.approve(id)).hasMessageContaining("EXPIRED");
        assertThat(w.order("ORD-1002").status()).isEqualTo(OrderStatus.PROCESSING);
    }

    @Test
    void theSamePendingCallIsStoredOnceAndTheQueueHasALimit() {
        assertThat(cancel("ORD-1002", "reason one").approvalId()).isEqualTo("A-1");
        assertThat(cancel("ORD-1002", "reason one").approvalId()).as("the model asked again").isEqualTo("A-1");
        assertThat(cancel("ORD-1002", "reason two").approvalId()).as("another reason is still the same request").isEqualTo("A-1");
        CallRecord spaced = w.gate.handle("C-1", "test", 1, new ToolRequest("t", "cancel_order", "{ \"reason\" : \"changed my mind\",  \"orderId\" : \"ORD-1002\" }"), Catalogue.PRECISE);
        assertThat(spaced.approvalId()).as("so is other spacing and another order of the names").isEqualTo("A-1");
        assertThat(refund("ORD-1001", 60).approvalId()).isEqualTo("A-2");
        assertThat(refund("ORD-1001", 70).approvalId()).as("another amount is another request").isEqualTo("A-3");
        CallRecord fourth = refund("ORD-1001", 80);
        assertThat(fourth.outcome()).isEqualTo(Outcome.REFUSED);
        assertThat(fourth.result()).contains("Too many requests are already waiting");
        assertThat(w.approvals.list(null)).hasSize(3);
        w.service.reject("A-1");
        assertThat(refund("ORD-1001", 80).outcome()).as("room again").isEqualTo(Outcome.QUEUED);
    }

    private CallRecord refund(String order, int euros) {
        return w.gate.handle("C-1", "test", 1, new ToolRequest("t", "refund_order", "{\"orderId\":\"" + order + "\",\"amountEuros\":" + euros + ",\"reason\":\"test\"}"), Catalogue.PRECISE);
    }

    /** One customer cannot fill the queue for everybody else. */
    @Test
    void oneCustomerCanOnlyHaveSoManyRequestsWaiting() {
        ApprovalQueue queue = new ApprovalQueue(15, 10, 2, w.clock);
        queue.request("C-1", "refund_order", "{\"orderId\":\"ORD-1001\",\"amountEuros\":30}", "r");
        queue.request("C-1", "refund_order", "{\"orderId\":\"ORD-1001\",\"amountEuros\":31}", "r");
        assertThatThrownBy(() -> queue.request("C-1", "refund_order", "{\"orderId\":\"ORD-1001\",\"amountEuros\":32}", "r"))
                .isInstanceOf(ToolFailure.class).hasMessageContaining("already has 2 requests waiting");
        assertThat(queue.request("C-2", "cancel_order", "{\"orderId\":\"ORD-1003\"}", "r").id()).as("the other customer is not affected").isEqualTo("A-3");
        w.clock.forward(Duration.ofMinutes(16));
        assertThat(queue.request("C-1", "refund_order", "{\"orderId\":\"ORD-1001\",\"amountEuros\":32}", "r").status()).as("expired requests free their place").isEqualTo(ApprovalStatus.PENDING);
    }

    @Test
    void aRequestExpiresAfterTheConfiguredMinutesAndNotBefore() {
        ApprovalQueue queue = new ApprovalQueue(15, 10, 5, w.clock);
        queue.request("C-1", "cancel_order", "{\"orderId\":\"ORD-1002\"}", "r");
        w.clock.forward(Duration.ofMinutes(15));
        assertThat(queue.list(null).get(0).status()).as("exactly at the limit it still waits").isEqualTo(ApprovalStatus.PENDING);
        w.clock.forward(Duration.ofSeconds(1));
        assertThat(queue.list(null).get(0).status()).isEqualTo(ApprovalStatus.EXPIRED);
    }

    /** The queue is in memory, so what is decided cannot be kept for ever. Waiting requests are never dropped. */
    @Test
    void onlyTheNewestDecidedRequestsAreKept() {
        ApprovalQueue queue = new ApprovalQueue(15, 10, 5, w.clock);
        String waiting = queue.request("C-2", "cancel_order", "{\"orderId\":\"ORD-1003\"}", "r").id();
        for (int i = 0; i < 205; i++) {
            queue.reject(queue.request("C-1", "refund_order", "{\"orderId\":\"ORD-1001\",\"amountEuros\":" + (30 + i % 50) + "}", "r").id());
        }
        List<Approval> all = queue.list(null);
        assertThat(all).hasSize(201);
        assertThat(all.get(0).id()).as("newest first").isEqualTo("A-206");
        assertThat(all).extracting(Approval::id).contains(waiting).doesNotContain("A-2", "A-6");
    }

    /**
     * An approval runs while no other write is being decided. Otherwise a small refund could read "refunded so far" just before
     * an approved larger one lands, and pass a limit it should not pass.
     */
    @Test
    void anApprovalAndAWriteFromTheModelNeverRunAtTheSameTime() throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(3)) {
            pool.submit(() -> w.gate.oneWriteAtATime(() -> {
                inside.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return null;
            }));
            inside.await();
            Future<CallRecord> write = pool.submit(() -> w.gate.handle("C-1", "test", 1, new ToolRequest("t", "refund_order", "{\"orderId\":\"ORD-1005\",\"amountEuros\":5,\"reason\":\"arrived scratched\"}"), Catalogue.PRECISE));
            Future<CallRecord> read = pool.submit(() -> w.gate.handle("C-1", "test", 1, new ToolRequest("t", "order_status", "{\"orderId\":\"ORD-1005\"}"), Catalogue.PRECISE));
            try {
                assertThat(read.get(5, java.util.concurrent.TimeUnit.SECONDS).outcome()).as("a read is not held up").isEqualTo(Outcome.EXECUTED);
                assertThatThrownBy(() -> write.get(300, java.util.concurrent.TimeUnit.MILLISECONDS)).as("the write waits").isInstanceOf(java.util.concurrent.TimeoutException.class);
            } finally {
                release.countDown();   // whatever the checks said, the holder must let go, or closing the pool waits for ever
            }
            assertThat(write.get(5, java.util.concurrent.TimeUnit.SECONDS).outcome()).isEqualTo(Outcome.EXECUTED);
        }
    }

    @Test
    void anApprovedCallStillMeetsTheToolsOwnRules() {
        String shipped = cancel("ORD-1001", "do not want it").approvalId();
        Approval decided = w.service.approve(shipped);
        assertThat(decided.status()).isEqualTo(ApprovalStatus.FAILED);
        assertThat(decided.result()).contains("ORD-1001 is SHIPPED");
        assertThat(w.order("ORD-1001").status()).isEqualTo(OrderStatus.SHIPPED);

        String first = refund("ORD-1001", 150).approvalId();
        String second = refund("ORD-1001", 160).approvalId();
        assertThat(w.service.approve(first).status()).isEqualTo(ApprovalStatus.APPROVED);
        Approval late = w.service.approve(second);
        assertThat(late.status()).as("the situation changed since it was queued: 249 was paid, 150 is refunded").isEqualTo(ApprovalStatus.FAILED);
        assertThat(w.order("ORD-1001").refunded()).isEqualByComparingTo("150");
    }

    @Test
    void theListIsNewestFirstAndCanBeNarrowedToOneCustomer() {
        cancel("ORD-1002", "mine");
        w.gate.handle("C-2", "test", 1, new ToolRequest("t", "cancel_order", "{\"orderId\":\"ORD-1003\",\"reason\":\"theirs\"}"), Catalogue.PRECISE);
        assertThat(w.service.approvals(null)).extracting(Approval::id).containsExactly("A-2", "A-1");
        assertThat(w.service.approvals("C-2")).extracting(Approval::id).containsExactly("A-2");
        assertThat(w.service.approvals("")).hasSize(2);
        assertThatThrownBy(() -> w.service.approvals("everyone")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.service.approve("A-99")).hasMessage("There is no approval request A-99.");
        assertThatThrownBy(() -> w.service.approve("1; DROP")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theAuditTrailKeepsTheNewestEntriesAndCutsLongArguments() {
        AuditTrail trail = new AuditTrail(10, w.clock);
        for (int i = 1; i <= 12; i++) trail.record("C-1", "loop", "find_orders", "{\"n\":" + i + "}", "ALLOW", "EXECUTED", "");
        assertThat(trail.entries()).hasSize(10);
        assertThat(trail.entries().get(0).number()).isEqualTo(12);
        assertThat(trail.entries().get(9).number()).isEqualTo(3);
        assertThat(trail.entries().get(0).at()).isEqualTo("2026-12-21T10:00:00Z");
        trail.record("C-1", "loop", "find_products", "x".repeat(1_000), "-", "INVALID", "too long");
        assertThat(trail.entries().get(0).arguments()).hasSize(AuditTrail.ARGUMENTS_SHOWN + 3).endsWith("...");
        trail.record("C-1", "loop", "find_products", null, "-", "INVALID", "");
        assertThat(trail.entries().get(0).arguments()).isEmpty();
        trail.reset();
        assertThat(trail.entries()).isEmpty();
    }
}
