package com.aiengineering.tool_calling.support;

import com.aiengineering.tool_calling.domain.model.*;

import com.aiengineering.tool_calling.domain.port.ToolModel;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** A model that says what the test scripted, and keeps every request it was sent. When the script is empty it answers "done". */
public class ScriptedModel implements ToolModel {
    public record Sent(String system, List<Turn> turns, List<ToolDef> tools, Choice choice, int maxTokens, boolean parallel) {}

    public final Deque<ModelReply> script = new ArrayDeque<>();
    public final List<Sent> sent = new ArrayList<>();
    public RuntimeException failure;
    /** When set, every reply is this one: a model that never stops asking. */
    public ModelReply always;
    private int ids;

    public ScriptedModel asks(String tool, String arguments) {
        script.add(new ModelReply("", List.of(request(tool, arguments)), 100, 10, "tool_use"));
        return this;
    }

    public ScriptedModel asksAll(ToolRequest... requests) {
        script.add(new ModelReply("Let me check.", List.of(requests), 100, 10, "tool_use"));
        return this;
    }

    public ScriptedModel says(String text) {
        script.add(new ModelReply(text, List.of(), 150, 20, "end_turn"));
        return this;
    }

    public ToolRequest request(String tool, String arguments) {
        return new ToolRequest("toolu_" + (++ids), tool, arguments);
    }

    @Override
    public ModelReply reply(String system, List<Turn> turns, List<ToolDef> tools, Choice choice, int maxTokens, boolean parallel) {
        sent.add(new Sent(system, List.copyOf(turns), List.copyOf(tools), choice, maxTokens, parallel));
        if (failure != null) throw failure;
        if (always != null) return always;
        return script.isEmpty() ? new ModelReply("done", List.of(), 150, 20, "end_turn") : script.poll();
    }

    @Override
    public String engine() {
        return "scripted";
    }
}
