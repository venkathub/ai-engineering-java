package com.aiengineering.llm_fundamentals.domain.model;

/** The answer to a {@link ConversationRequest} with token counts and the finish reason (e.g. max_tokens = cut off). */
public record ConversationReport(String answer, Long inputTokens, Long outputTokens, String finishReason, Integer maxTokensUsed) {}
