package com.aiengineering.plainllm.tools;

import java.util.List;

/**
 * One model call with tools on offer. {@code parallel} false asks the model for at most one tool call per turn.
 * {@code choice} null means auto.
 */
public record ToolMessagesRequest(String system, List<ToolTurn> turns, List<ToolSpec> tools, ToolChoice choice, int maxTokens, boolean parallel) {
    public ToolMessagesRequest {
        turns = List.copyOf(turns);
        tools = tools == null ? List.of() : List.copyOf(tools);
        choice = choice == null ? ToolChoice.AUTO : choice;
    }
}
