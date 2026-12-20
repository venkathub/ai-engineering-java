package com.aiengineering.llm.chat;

import java.util.List;

/** One turn of a conversation with tools: user text, what the model said (text and tool requests), or the results of those requests. */
public sealed interface ToolTurn {
    record User(String text) implements ToolTurn {}

    record Assistant(String text, List<ToolCall> calls) implements ToolTurn {
        public Assistant {
            calls = calls == null ? List.of() : List.copyOf(calls);
        }
    }

    /** One result for every call of the assistant turn before it. */
    record Results(List<ToolResult> results) implements ToolTurn {
        public Results {
            results = List.copyOf(results);
        }
    }
}
