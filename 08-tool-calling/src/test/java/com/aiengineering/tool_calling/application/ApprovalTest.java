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
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Future<Boolean>> results = pool.invokeAll(java.util.Collections.nCopies(8, approve));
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
        assertThat(cancel("ORD-1002", "reason two").approvalId()).isEqualTo("A-2");
        assertThat(cancel("ORD-1002", "reason three").approvalId()).isEqualTo("A-3");
        CallRecord fourth = cancel("ORD-1002", "reason four");
        assertThat(fourth.outcome()).isEqualTo(Outcome.REFUSED);
        assertThat(fourth.result()).contains("Too many requests are already waiting");
        assertThat(w.approvals.list(null)).hasSize(3);
        w.service.reject("A-1");
        assertThat(cancel("ORD-1002", "reason four").outcome()).as("room again").isEqualTo(Outcome.QUEUED);
    }

    @Test
    void anApprovedCallStillMeetsTheToolsOwnRules() {
        String shipped = cancel("ORD-1001", "do not want it").approvalId();
        Approval decided = w.service.approve(shipped);
        assertThat(decided.status()).isEqualTo(ApprovalStatus.FAILED);
        assertThat(decided.result()).contains("ORD-1001 is SHIPPED");
        assertThat(w.order("ORD-1001").status()).isEqualTo(OrderStatus.SHIPPED);

        String first = cancel("ORD-1002", "first").approvalId();
        String second = cancel("ORD-1002", "second").approvalId();
        assertThat(w.service.approve(first).status()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(w.service.approve(second).status()).as("the situation changed since it was queued").isEqualTo(ApprovalStatus.FAILED);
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
