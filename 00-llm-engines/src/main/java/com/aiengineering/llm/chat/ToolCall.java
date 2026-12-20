package com.aiengineering.llm.chat;

/** The model asking for a tool to be run. {@code arguments} is JSON text the model wrote: untrusted input. {@code id} ties the result to the request. */
public record ToolCall(String id, String name, String arguments) {}
