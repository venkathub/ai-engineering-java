package com.aiengineering.plainllm.tools;

import java.util.List;

/**
 * What one model call gave back. With {@code stopReason} {@code tool_use} the model is waiting: {@code calls} holds what it wants
 * run, and it has not answered yet. Any text next to the calls is the model thinking aloud, not the answer.
 */
public record ToolReply(String text, List<ToolCall> calls, long inputTokens, long outputTokens, String stopReason) {
    public ToolReply {
        calls = calls == null ? List.of() : List.copyOf(calls);
    }
}
