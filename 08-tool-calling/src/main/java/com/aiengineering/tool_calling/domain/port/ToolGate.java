package com.aiengineering.tool_calling.domain.port;

import com.aiengineering.tool_calling.domain.model.ToolOutput;

/**
 * <b>Port</b>: the one door every tool request goes through, whoever runs the loop. It checks the arguments, asks the policy, runs
 * the tool or queues it, writes the audit line, and returns the text for the model.
 */
@FunctionalInterface
public interface ToolGate {
    ToolOutput call(String name, String argumentsJson);
}
