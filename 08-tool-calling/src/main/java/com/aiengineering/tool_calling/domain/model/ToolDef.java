package com.aiengineering.tool_calling.domain.model;

/**
 * One tool: what the model is told (name, description, the JSON schema of its arguments) and what kind of thing it does.
 * The model never sees {@code kind}; it is for the policy.
 */
public record ToolDef(String name, String description, String schema, ToolKind kind) {}
