package com.aiengineering.tool_calling.domain.model;

import java.util.List;

/** One reply of the model. With {@code calls} it is waiting for results; without, {@code text} is its answer. */
public record ModelReply(String text, List<ToolRequest> calls, long inputTokens, long outputTokens, String stopReason) {
    public ModelReply {
        text = text == null ? "" : text;
        calls = calls == null ? List.of() : List.copyOf(calls);
    }
}
