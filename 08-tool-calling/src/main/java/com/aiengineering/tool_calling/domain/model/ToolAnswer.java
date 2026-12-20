package com.aiengineering.tool_calling.domain.model;

/** The result of one tool request as it is sent back to the model, tied to the request by its id. */
public record ToolAnswer(String callId, String name, String content, boolean error) {}
