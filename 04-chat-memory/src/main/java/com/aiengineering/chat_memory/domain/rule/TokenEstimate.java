package com.aiengineering.chat_memory.domain.rule;

import com.aiengineering.chat_memory.domain.model.Turn;

import java.util.List;

/**
 * A rough token count without calling anyone: about 4 characters per token for English text, plus a few tokens of framing per message.
 * <b>Why an estimate</b>: it is free and instant, good enough to see history grow. <b>Not</b> good enough to bill by: the provider's real
 * count comes back with every answer ({@code usage.inputTokens}), and code, numbers and non-English text use more tokens per character.
 */
public final class TokenEstimate {
    static final int CHARS_PER_TOKEN = 4;
    static final int PER_MESSAGE = 4;

    private TokenEstimate() {}

    public static int of(String text) {
        return text == null || text.isEmpty() ? 0 : (text.length() + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN;
    }

    /** One message as it travels: its text plus the framing. */
    public static int of(Turn turn) {
        return of(turn.text()) + PER_MESSAGE;
    }

    public static int of(List<Turn> turns) {
        return turns.stream().mapToInt(TokenEstimate::of).sum();
    }

    public static int of(String system, List<Turn> turns) {
        return of(system) + of(turns);
    }
}
