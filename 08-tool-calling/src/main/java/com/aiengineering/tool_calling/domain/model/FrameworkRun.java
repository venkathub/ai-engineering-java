package com.aiengineering.tool_calling.domain.model;

import java.util.List;

/**
 * The same question answered through Spring AI's own tool loop.
 *
 * @param calls        every tool request that reached this module's gate, in order
 * @param inputTokens  as Spring AI reports them for the request; null when it reports none
 */
public record FrameworkRun(String customer, String question, String answer, List<CallRecord> calls, Long inputTokens, Long outputTokens, long millis, List<ToolDef> derived, String note) {}
