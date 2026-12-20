package com.aiengineering.llm.chat;

/** One tool as the model is told about it: a name, a description (the model's only manual) and the JSON schema of its arguments, as text. */
public record ToolSpec(String name, String description, String inputSchema) {}
