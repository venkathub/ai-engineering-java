package com.aiengineering.tool_calling.infrastructure.llm;

import com.aiengineering.llm.chat.LlmToolChat;
import com.aiengineering.llm.chat.ToolCall;
import com.aiengineering.llm.chat.ToolChoice;
import com.aiengineering.llm.chat.ToolOutcome;
import com.aiengineering.llm.chat.ToolResult;
import com.aiengineering.llm.chat.ToolSpec;
import com.aiengineering.llm.chat.ToolTurn;
import com.aiengineering.tool_calling.domain.model.Choice;
import com.aiengineering.tool_calling.domain.model.ModelReply;
import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.ToolRequest;
import com.aiengineering.tool_calling.domain.model.Turn;
import com.aiengineering.tool_calling.domain.port.ToolModel;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * <b>Adapter</b>: the module's {@link ToolModel} port on the shared engines ({@code 00-llm-engines}). The engine switch decides
 * whether the call goes through Spring AI, plain Java or the official SDK; all three send the same request and none runs a tool.
 */
@Component
public class LlmToolModel implements ToolModel {
    private final LlmToolChat chat;

    public LlmToolModel(LlmToolChat chat) {
        this.chat = chat;
    }

    @Override
    public ModelReply reply(String system, List<Turn> turns, List<ToolDef> tools, Choice choice, int maxTokens, boolean parallel) {
        List<ToolTurn> sent = turns.stream().map(LlmToolModel::turn).toList();
        ToolOutcome out = chat.complete(new com.aiengineering.llm.chat.ToolRequest(system, sent, tools.stream().map(t -> new ToolSpec(t.name(), t.description(), t.schema())).toList(),
                new ToolChoice(choice.mode(), choice.name()), maxTokens, parallel));
        return new ModelReply(out.text(), out.calls().stream().map(c -> new ToolRequest(c.id(), c.name(), c.arguments())).toList(),
                out.inputTokens() == null ? 0 : out.inputTokens(), out.outputTokens() == null ? 0 : out.outputTokens(), out.finishReason());
    }

    private static ToolTurn turn(Turn turn) {
        return switch (turn) {
            case Turn.User u -> new ToolTurn.User(u.text());
            case Turn.Assistant a -> new ToolTurn.Assistant(a.text(), a.calls().stream().map(c -> new ToolCall(c.id(), c.name(), c.arguments())).toList());
            case Turn.Results r -> new ToolTurn.Results(r.answers().stream().map(x -> new ToolResult(x.callId(), x.name(), x.content(), x.error())).toList());
        };
    }

    @Override
    public String engine() {
        return chat.activeProvider();
    }
}
