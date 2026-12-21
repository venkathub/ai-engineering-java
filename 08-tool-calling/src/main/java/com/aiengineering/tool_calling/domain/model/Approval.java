package com.aiengineering.tool_calling.domain.model;

/**
 * A write the model asked for that waits for a person. It stores the exact call, so approving runs what was asked and nothing else.
 *
 * @param result what the tool said when the call was run after approval; null before
 */
public record Approval(String id, String customer, String tool, String arguments, String reason, ApprovalStatus status, String createdAt, String decidedAt, String result) {
    public Approval with(ApprovalStatus next, String at, String outcome) {
        return new Approval(id, customer, tool, arguments, reason, next, createdAt, at, outcome);
    }
}
