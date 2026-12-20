package com.aiengineering.rag_advanced.domain.model;

/** What the model returned for one call. */
public record Reply(String text, int inputTokens, int outputTokens, String finishReason) {}
