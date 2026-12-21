package com.aiengineering.tool_calling.application;

import com.aiengineering.tool_calling.domain.model.Choice;
import com.aiengineering.tool_calling.domain.model.ModelReply;
import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.Turn;
import com.aiengineering.tool_calling.domain.port.ToolModel;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Step: one model call. It sends the system prompt, the whole conversation so far and the tool definitions, and gets back either
 * text or tool requests. Every round of a request is one call of this bean, so the journal shows how many model calls a question
 * cost.
 */
@Component
public class ModelTurn {
    private final ToolModel model;

    public ModelTurn(ToolModel model) {
        this.model = model;
    }

    public ModelReply ask(String system, List<Turn> turns, List<ToolDef> tools, Choice choice, int maxTokens, boolean parallel) {
        return model.reply(system, turns, tools, choice, maxTokens, parallel);
    }

    public String engine() {
        return model.engine();
    }
}
