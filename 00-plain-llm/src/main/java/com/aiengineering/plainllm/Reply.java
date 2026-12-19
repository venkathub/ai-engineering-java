package com.aiengineering.plainllm;

/**
 * One finished reply: text, the provider's token counts and the stop reason.
 * {@code cacheReadTokens} / {@code cacheWriteTokens} are Anthropic's prompt-cache counters (0 when caching was not used or not available);
 * for Anthropic {@code inputTokens} EXCLUDES those, so the prompt size is the sum of the three.
 */
public record Reply(String text, long inputTokens, long outputTokens, String stopReason, long cacheReadTokens, long cacheWriteTokens) {
    public Reply(String text, long inputTokens, long outputTokens, String stopReason) {
        this(text, inputTokens, outputTokens, stopReason, 0, 0);
    }
}
