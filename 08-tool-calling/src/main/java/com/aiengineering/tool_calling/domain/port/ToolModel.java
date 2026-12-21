package com.aiengineering.tool_calling.domain.port;

import com.aiengineering.tool_calling.domain.model.Choice;
import com.aiengineering.tool_calling.domain.model.ModelReply;
import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.Turn;
import java.util.List;

/**
 * <b>Port</b>: one model call with tools on offer.
 * <ul>
 *   <li><b>The model never runs anything.</b> It replies with text, or with requests: a tool name and arguments. The application
 *       decides what to do with each request and calls again with the results.</li>
 *   <li><b>The model keeps no state</b>: every call sends the whole conversation so far, including its own earlier requests and
 *       their results.</li>
 * </ul>
 */
public interface ToolModel {
    ModelReply reply(String system, List<Turn> turns, List<ToolDef> tools, Choice choice, int maxTokens, boolean parallel);

    /** Which engine answers, for display. */
    String engine();
}
