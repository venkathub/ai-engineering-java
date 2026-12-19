package com.aiengineering.prompt_engineering.domain.model;

/** The model's answer plus the provider's own token counts (null when the provider did not report them). */
public record ChatOutcome(String answer, Long inputTokens, Long outputTokens, String finishReason) {
    public long totalTokens() {
        return (inputTokens == null ? 0 : inputTokens) + (outputTokens == null ? 0 : outputTokens);
    }
}
