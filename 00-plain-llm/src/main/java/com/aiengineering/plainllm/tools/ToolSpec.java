package com.aiengineering.plainllm.tools;

/**
 * One tool as the model is told about it: a name, a description and the JSON schema of its arguments (as text).
 * The description is the model's only manual for the tool.
 */
public record ToolSpec(String name, String description, String inputSchema) {}
