package com.aiengineering.rag_advanced.domain.rule;

/** <b>Rule</b>: a rough token count without a tokenizer, about four characters per token for English text. Good for a cost guess, not for a bill. */
public final class TokenEstimate {
    private TokenEstimate() {}

    public static int of(String text) {
        return text == null || text.isEmpty() ? 0 : (text.length() + 3) / 4;
    }
}
