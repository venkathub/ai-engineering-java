package com.aiengineering.plainllm.tools;

/** What running a tool gave, sent back to the model as text. {@code error} tells the model the call failed, so it can correct itself. */
public record ToolResult(String callId, String name, String content, boolean error) {}
