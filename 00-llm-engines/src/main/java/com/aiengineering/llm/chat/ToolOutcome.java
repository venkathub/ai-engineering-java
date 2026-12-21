package com.aiengineering.llm.chat;

import java.util.List;

/**
 * What one model call gave back. When {@code calls} is not empty the model is waiting for results and has not answered yet;
 * text next to calls is the model thinking aloud. {@code finishReason} is lower case on every engine ({@code tool_use}, {@code end_turn}).
 */
public record ToolOutcome(String text, List<ToolCall> calls, Long inputTokens, Long outputTokens, String finishReason) {
    public ToolOutcome {
        text = text == null ? "" : text;
        calls = calls == null ? List.of() : List.copyOf(calls);
        finishReason = finishReason == null ? null : finishReason.toLowerCase(java.util.Locale.ROOT);
    }
}
