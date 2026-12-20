package com.aiengineering.llm.chat;

/** What a tool gave, as text for the model. {@code error} tells the model the call failed so it can correct itself. */
public record ToolResult(String callId, String name, String content, boolean error) {}
