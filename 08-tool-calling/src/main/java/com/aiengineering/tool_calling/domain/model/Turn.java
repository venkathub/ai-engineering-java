package com.aiengineering.tool_calling.domain.model;

import java.util.List;

/** One turn of a conversation with tools: the user's text, what the model said (text and tool requests), or the results of those requests. */
public sealed interface Turn {
    record User(String text) implements Turn {}

    record Assistant(String text, List<ToolRequest> calls) implements Turn {
        public Assistant {
            calls = List.copyOf(calls);
        }
    }

    record Results(List<ToolAnswer> answers) implements Turn {
        public Results {
            answers = List.copyOf(answers);
        }
    }
}
