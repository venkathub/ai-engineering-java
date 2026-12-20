package com.aiengineering.plainllm.tools;

import java.util.List;

/**
 * One turn of a conversation that uses tools. A plain chat has two kinds of turn (user text, assistant text); tools add two more:
 * an assistant turn that <i>asks for calls</i>, and a turn that <i>carries their results</i> back.
 */
public sealed interface ToolTurn {
    record User(String text) implements ToolTurn {}

    /** What the model said: text, tool requests, or both. */
    record Assistant(String text, List<ToolCall> calls) implements ToolTurn {
        public Assistant {
            calls = calls == null ? List.of() : List.copyOf(calls);
        }
    }

    /** One result for every call of the assistant turn before it. The API refuses a conversation where a call has no result. */
    record Results(List<ToolResult> results) implements ToolTurn {
        public Results {
            results = List.copyOf(results);
        }
    }
}
