package com.aiengineering.llm.chat;

/**
 * What came back from one LLM call: the text, the provider's real token counts, and why it stopped.
 * {@code cacheReadTokens} / {@code cacheWriteTokens}: prompt-cache counters (null = the provider did not say). For Anthropic {@code inputTokens}
 * EXCLUDES them, so the whole prompt is the sum of the three.
 */
public record ChatOutcome(String answer, Long inputTokens, Long outputTokens, String finishReason, Long cacheReadTokens, Long cacheWriteTokens) {
    /** Providers spell the stop reason differently (Spring AI says STOP, the raw APIs say stop): one spelling for everyone. */
    public ChatOutcome {
        finishReason = finishReason == null ? null : finishReason.toLowerCase(java.util.Locale.ROOT);
    }

    /** Without cache counters. */
    public ChatOutcome(String answer, Long inputTokens, Long outputTokens, String finishReason) {
        this(answer, inputTokens, outputTokens, finishReason, null, null);
    }

    public long totalTokens() {
        return (inputTokens == null ? 0 : inputTokens) + (outputTokens == null ? 0 : outputTokens);
    }
}
