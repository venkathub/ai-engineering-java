package com.aiengineering.prompt_engineering.domain.model;

import com.aiengineering.llm.chat.ChatOutcome;

/** Tokens spent by one model call. Prompt techniques are a cost trade-off, so every result carries this. */
public record Usage(long inputTokens, long outputTokens) {
    public static Usage of(ChatOutcome o) {
        return new Usage(o.inputTokens() == null ? 0 : o.inputTokens(), o.outputTokens() == null ? 0 : o.outputTokens());
    }
}
