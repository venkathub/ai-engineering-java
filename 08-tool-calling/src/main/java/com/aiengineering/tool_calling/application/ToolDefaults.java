package com.aiengineering.tool_calling.application;

import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The module's settings ({@code app.tools.*}), checked once at start-up so a wrong value stops the app with a message that names the property. */
@Component
public final class ToolDefaults {
    private final int maxRounds;
    private final int maxToolCalls;
    private final int toolTimeoutMillis;
    private final int maxAnswerTokens;
    private final BigDecimal refundAutoLimit;
    private final BigDecimal refundApprovalLimit;
    private final int approvalMinutes;
    private final int maxPendingApprovals;
    private final int maxPendingPerCustomer;
    private final int auditSize;

    public ToolDefaults(@Value("${app.tools.max-rounds}") int maxRounds, @Value("${app.tools.max-tool-calls}") int maxToolCalls,
                        @Value("${app.tools.tool-timeout-ms}") int toolTimeoutMillis, @Value("${app.tools.max-answer-tokens}") int maxAnswerTokens,
                        @Value("${app.tools.refund-auto-limit}") BigDecimal refundAutoLimit, @Value("${app.tools.refund-approval-limit}") BigDecimal refundApprovalLimit,
                        @Value("${app.tools.approval-minutes}") int approvalMinutes, @Value("${app.tools.max-pending-approvals}") int maxPendingApprovals,
                        @Value("${app.tools.max-pending-per-customer}") int maxPendingPerCustomer,
                        @Value("${app.tools.audit-size}") int auditSize) {
        if (maxRounds < 1 || maxRounds > 8) throw new IllegalStateException("app.tools.max-rounds must be 1 to 8, not " + maxRounds + ".");
        if (maxToolCalls < 1 || maxToolCalls > 20) throw new IllegalStateException("app.tools.max-tool-calls must be 1 to 20, not " + maxToolCalls + ".");
        if (toolTimeoutMillis < 100 || toolTimeoutMillis > 10_000) throw new IllegalStateException("app.tools.tool-timeout-ms must be 100 to 10000, not " + toolTimeoutMillis + ".");
        if (maxAnswerTokens < 50 || maxAnswerTokens > 2_000) throw new IllegalStateException("app.tools.max-answer-tokens must be 50 to 2000, not " + maxAnswerTokens + ".");
        if (refundAutoLimit.signum() < 0) throw new IllegalStateException("app.tools.refund-auto-limit must not be negative.");
        if (refundApprovalLimit.compareTo(refundAutoLimit) < 0) throw new IllegalStateException("app.tools.refund-approval-limit must not be below app.tools.refund-auto-limit.");
        if (approvalMinutes < 1) throw new IllegalStateException("app.tools.approval-minutes must be at least 1, not " + approvalMinutes + ".");
        if (maxPendingApprovals < 1) throw new IllegalStateException("app.tools.max-pending-approvals must be at least 1, not " + maxPendingApprovals + ".");
        if (maxPendingPerCustomer < 1 || maxPendingPerCustomer > maxPendingApprovals) {
            throw new IllegalStateException("app.tools.max-pending-per-customer must be 1 to app.tools.max-pending-approvals, not " + maxPendingPerCustomer + ".");
        }
        if (auditSize < 10) throw new IllegalStateException("app.tools.audit-size must be at least 10, not " + auditSize + ".");
        this.maxRounds = maxRounds;
        this.maxToolCalls = maxToolCalls;
        this.toolTimeoutMillis = toolTimeoutMillis;
        this.maxAnswerTokens = maxAnswerTokens;
        this.refundAutoLimit = refundAutoLimit;
        this.refundApprovalLimit = refundApprovalLimit;
        this.approvalMinutes = approvalMinutes;
        this.maxPendingApprovals = maxPendingApprovals;
        this.maxPendingPerCustomer = maxPendingPerCustomer;
        this.auditSize = auditSize;
    }

    public int maxRounds() { return maxRounds; }
    public int maxToolCalls() { return maxToolCalls; }
    public int toolTimeoutMillis() { return toolTimeoutMillis; }
    public int maxAnswerTokens() { return maxAnswerTokens; }
    public BigDecimal refundAutoLimit() { return refundAutoLimit; }
    public BigDecimal refundApprovalLimit() { return refundApprovalLimit; }
    public int approvalMinutes() { return approvalMinutes; }
    public int maxPendingApprovals() { return maxPendingApprovals; }
    public int maxPendingPerCustomer() { return maxPendingPerCustomer; }
    public int auditSize() { return auditSize; }
}
