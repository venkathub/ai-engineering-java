package com.aiengineering.tool_calling.domain.model;

/**
 * The model asking for one tool to be run. Everything in it was written by the model: the name may not exist and the arguments
 * may be anything. {@code id} is the provider's id for this request; the result must carry it back.
 */
public record ToolRequest(String id, String name, String arguments) {}
