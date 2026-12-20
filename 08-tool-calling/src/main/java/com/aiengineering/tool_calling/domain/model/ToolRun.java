package com.aiengineering.tool_calling.domain.model;

import java.util.List;

/**
 * A whole request: the question, every model call, every tool request with its decision, and the answer.
 *
 * @param stopped      why the loop ended: {@code answered}, {@code round-limit}, or the provider's stop reason when it cut the reply
 * @param offered      the tools the model was told about
 * @param definitionTokens an estimate of what telling the model about those tools costs on every model call
 */
public record ToolRun(String customer, String question, String answer, String stopped, int rounds, int modelCalls, int toolRequests, int executed,
                      long inputTokens, long outputTokens, long millis, String engine, List<String> offered, int definitionTokens,
                      List<ModelStep> steps, List<CallRecord> calls, String system) {}
