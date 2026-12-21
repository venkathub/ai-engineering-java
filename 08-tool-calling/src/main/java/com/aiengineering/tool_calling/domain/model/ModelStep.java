package com.aiengineering.tool_calling.domain.model;

/** One model call of a run: what it cost and whether it asked for tools or answered. */
public record ModelStep(int round, String text, int toolRequests, long inputTokens, long outputTokens, String stopReason, long millis) {}
