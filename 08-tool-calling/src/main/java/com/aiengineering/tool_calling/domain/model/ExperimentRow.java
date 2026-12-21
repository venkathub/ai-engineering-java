package com.aiengineering.tool_calling.domain.model;

/** How one way of describing the tools did over the fixed questions. */
public record ExperimentRow(String descriptions, int questions, int rightTool, int validArguments, int noToolCalled, long inputTokens, long outputTokens, int definitionTokens) {}
