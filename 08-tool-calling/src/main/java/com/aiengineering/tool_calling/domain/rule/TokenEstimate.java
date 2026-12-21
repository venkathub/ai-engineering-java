package com.aiengineering.tool_calling.domain.rule;

/** A rough token count: about four characters per token for English text and JSON. An estimate for comparing sizes, not a bill. */
public final class TokenEstimate {
    private TokenEstimate() {}

    public static int of(String text) {
        return text == null || text.isEmpty() ? 0 : Math.max(1, (int) Math.ceil(text.length() / 4.0));
    }
}
