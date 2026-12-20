package com.aiengineering.tool_calling.domain.model;

/**
 * One tool request and everything that was decided about it.
 *
 * @param round      which model reply asked for it (1 = the first)
 * @param problem    why the arguments were not accepted, or null
 * @param decision   the policy's decision, or null when it was never asked (invalid or skipped)
 * @param result     the text that went back to the model
 * @param approvalId the approval request this call is waiting on, or null
 */
public record CallRecord(int round, String id, String tool, String arguments, String problem, Decision decision, String reason, Outcome outcome, String result,
                         boolean error, long millis, String approvalId) {}
