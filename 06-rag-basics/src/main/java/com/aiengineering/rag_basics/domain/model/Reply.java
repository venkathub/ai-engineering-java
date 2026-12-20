package com.aiengineering.rag_basics.domain.model;

/** What the model returned for one call. */
public record Reply(String text, int inputTokens, int outputTokens, String finishReason) {}
