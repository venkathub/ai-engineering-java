package com.aiengineering.tool_calling.domain.port;

import com.aiengineering.tool_calling.domain.model.ToolDef;
import java.util.List;

/**
 * <b>Port</b>: a framework that runs the whole tool loop itself. The application hands it the question and a {@link ToolGate};
 * the framework calls the model, calls the gate for each tool request, and returns the final answer.
 */
public interface FrameworkTools {
    Reply ask(String system, String question, int maxTokens, ToolGate gate);

    /** The tools as the framework describes them to the model, derived from Java method signatures. */
    List<ToolDef> derived();

    record Reply(String answer, Long inputTokens, Long outputTokens) {}
}
