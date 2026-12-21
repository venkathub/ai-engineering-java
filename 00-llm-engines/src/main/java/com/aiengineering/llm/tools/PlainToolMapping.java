package com.aiengineering.llm.tools;

import com.aiengineering.llm.chat.ToolOutcome;
import com.aiengineering.llm.chat.ToolRequest;
import com.aiengineering.llm.chat.ToolTurn;
import com.aiengineering.plainllm.tools.ToolCall;
import com.aiengineering.plainllm.tools.ToolChoice;
import com.aiengineering.plainllm.tools.ToolMessagesRequest;
import com.aiengineering.plainllm.tools.ToolReply;
import com.aiengineering.plainllm.tools.ToolResult;
import com.aiengineering.plainllm.tools.ToolSpec;
import java.util.List;

/** The port's records to and from the records of the two client libraries (which share one set). Used by the plain and the SDK adapter. */
public final class PlainToolMapping {
    private PlainToolMapping() {}

    public static ToolMessagesRequest toClient(ToolRequest req, int defaultMaxTokens) {
        List<com.aiengineering.plainllm.tools.ToolTurn> turns = req.turns().stream().map(PlainToolMapping::turn).toList();
        return new ToolMessagesRequest(req.system(), turns, req.tools().stream().map(t -> new ToolSpec(t.name(), t.description(), t.inputSchema())).toList(),
                new ToolChoice(req.choice().mode(), req.choice().name()), req.maxTokens() != null ? req.maxTokens() : defaultMaxTokens, req.parallel());
    }

    private static com.aiengineering.plainllm.tools.ToolTurn turn(ToolTurn turn) {
        return switch (turn) {
            case ToolTurn.User u -> new com.aiengineering.plainllm.tools.ToolTurn.User(u.text());
            case ToolTurn.Assistant a -> new com.aiengineering.plainllm.tools.ToolTurn.Assistant(a.text(),
                    a.calls().stream().map(c -> new ToolCall(c.id(), c.name(), c.arguments())).toList());
            case ToolTurn.Results r -> new com.aiengineering.plainllm.tools.ToolTurn.Results(
                    r.results().stream().map(x -> new ToolResult(x.callId(), x.name(), x.content(), x.error())).toList());
        };
    }

    public static ToolOutcome toOutcome(ToolReply r) {
        return new ToolOutcome(r.text(), r.calls().stream().map(c -> new com.aiengineering.llm.chat.ToolCall(c.id(), c.name(), c.arguments())).toList(),
                r.inputTokens(), r.outputTokens(), r.stopReason());
    }
}
