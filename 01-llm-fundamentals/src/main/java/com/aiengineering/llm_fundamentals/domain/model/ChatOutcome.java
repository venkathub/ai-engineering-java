package com.aiengineering.llm_fundamentals.domain.model;

/** What came back from one LLM call: the text, the provider's real token counts, and why it stopped. */
public record ChatOutcome(String answer, Long inputTokens, Long outputTokens, String finishReason) {
    public long totalTokens() {
        return (inputTokens == null ? 0 : inputTokens) + (outputTokens == null ? 0 : outputTokens);
    }
}
