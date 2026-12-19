package com.aiengineering.llm_fundamentals.domain.model;

/** What came back from one LLM call: the text, the provider's real token counts, and why it stopped. */
public record ChatOutcome(String answer, Long inputTokens, Long outputTokens, String finishReason) {
    /** Providers spell the stop reason differently (Spring AI says STOP, the raw APIs say stop): one spelling for everyone. */
    public ChatOutcome {
        finishReason = finishReason == null ? null : finishReason.toLowerCase(java.util.Locale.ROOT);
    }

    public long totalTokens() {
        return (inputTokens == null ? 0 : inputTokens) + (outputTokens == null ? 0 : outputTokens);
    }
}
