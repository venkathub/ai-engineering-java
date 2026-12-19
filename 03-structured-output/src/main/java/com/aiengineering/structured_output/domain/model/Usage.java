package com.aiengineering.structured_output.domain.model;

/** Tokens a call (or a whole retry loop) consumed. Tokens are what you pay for, so every result carries them. */
public record Usage(long inputTokens, long outputTokens) {
    public static final Usage NONE = new Usage(0, 0);

    public Usage plus(Usage other) {
        return new Usage(inputTokens + other.inputTokens, outputTokens + other.outputTokens);
    }
}
