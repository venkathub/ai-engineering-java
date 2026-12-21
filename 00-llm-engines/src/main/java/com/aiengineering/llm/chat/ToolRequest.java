package com.aiengineering.llm.chat;

import java.util.List;

/** One model call with tools on offer. {@code choice} null means auto; {@code parallel} false asks for at most one tool call per turn. */
public record ToolRequest(String system, List<ToolTurn> turns, List<ToolSpec> tools, ToolChoice choice, Integer maxTokens, boolean parallel) {
    public ToolRequest {
        turns = List.copyOf(turns);
        tools = tools == null ? List.of() : List.copyOf(tools);
        choice = choice == null ? ToolChoice.AUTO : choice;
    }
}
