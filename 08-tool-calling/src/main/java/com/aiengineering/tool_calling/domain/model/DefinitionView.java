package com.aiengineering.tool_calling.domain.model;

import java.util.List;

/** The tool definitions as the model receives them, with an estimate of what they cost on every model call. */
public record DefinitionView(String descriptions, List<ToolDef> tools, int estimatedTokens, String note) {}
