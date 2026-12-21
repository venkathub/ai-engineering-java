package com.aiengineering.tool_calling.application;

import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.rule.Arguments;
import org.springframework.stereotype.Component;

/** Step: do the arguments the model wrote fit the tool's schema? Returns the problem as a sentence for the model, or null. See {@link Arguments}. */
@Component
public class ArgumentCheck {
    public String problem(ToolDef tool, String arguments) {
        return Arguments.problem(tool.schema(), arguments);
    }
}
