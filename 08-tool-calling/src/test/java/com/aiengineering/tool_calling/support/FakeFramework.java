package com.aiengineering.tool_calling.support;

import com.aiengineering.tool_calling.domain.model.*;

import com.aiengineering.tool_calling.domain.port.FrameworkTools;
import com.aiengineering.tool_calling.domain.port.ToolGate;
import java.util.ArrayList;
import java.util.List;

/** A framework loop without a framework: it makes the scripted tool requests through the gate it is given, then answers. */
public class FakeFramework implements FrameworkTools {
    public final List<String[]> requests = new ArrayList<>();
    public final List<ToolOutput> outputs = new ArrayList<>();
    public String system;
    public int maxTokens;
    /** Set to play a loop that the limit stopped while the model still asked for a tool. */
    public boolean unfinished;

    @Override
    public Reply ask(String system, String question, int maxTokens, int maxModelCalls, ToolGate gate) {
        this.system = system;
        this.maxTokens = maxTokens;
        for (String[] r : requests) outputs.add(gate.call(r[0], r[1]));
        return new Reply("framework answer to: " + question, 321L, 45L, unfinished);
    }

    @Override
    public List<ToolDef> derived() {
        return List.of(new ToolDef("order_status", "derived", "{\"type\":\"object\"}", ToolKind.READ));
    }
}
