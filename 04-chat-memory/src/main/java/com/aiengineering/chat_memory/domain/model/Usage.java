package com.aiengineering.chat_memory.domain.model;

/** Tokens one call consumed, as the provider reported them. Resent history is paid for again as input tokens on every turn. */
public record Usage(long inputTokens, long outputTokens) {
    public static final Usage NONE = new Usage(0, 0);

    public Usage plus(Usage other) {
        return new Usage(inputTokens + other.inputTokens, outputTokens + other.outputTokens);
    }
}
