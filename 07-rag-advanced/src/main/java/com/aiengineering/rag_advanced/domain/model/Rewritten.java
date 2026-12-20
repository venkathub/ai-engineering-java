package com.aiengineering.rag_advanced.domain.model;

/** A question made standalone. {@code changed} is false when the model returned the question as it was, or when there was no history and no call was made. */
public record Rewritten(String question, String standalone, boolean changed, boolean modelCalled, int inputTokens, int outputTokens) {}
