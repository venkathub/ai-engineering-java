package com.aiengineering.tool_calling.domain.port;

import com.aiengineering.tool_calling.domain.model.ToolDef;
import java.util.List;

/**
 * <b>Port</b>: a framework that runs the whole tool loop itself. The application hands it the question and a {@link ToolGate};
 * the framework calls the model, calls the gate for each tool request, and returns the final answer.
 */
public interface FrameworkTools {
    /** {@code maxModelCalls}: after that many model calls the framework stops, even if the model still asks for tools. */
    Reply ask(String system, String question, int maxTokens, int maxModelCalls, ToolGate gate);

    /** The tools as the framework describes them to the model, derived from Java method signatures. */
    List<ToolDef> derived();

    /** {@code unfinished}: the model still asked for a tool when the limit stopped the loop, so {@code answer} is not a final answer. */
    record Reply(String answer, Long inputTokens, Long outputTokens, boolean unfinished) {}
}
