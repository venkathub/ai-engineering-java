package com.aiengineering.tool_calling.domain.model;

import java.math.BigDecimal;

/** The limits in force, for the page. */
public record Settings(int maxRounds, int maxToolCalls, int toolTimeoutMillis, int maxAnswerTokens, BigDecimal refundAutoLimit, BigDecimal refundApprovalLimit,
                       int approvalMinutes, int maxPendingApprovals, int maxPendingPerCustomer, int auditSize, String engine) {}
