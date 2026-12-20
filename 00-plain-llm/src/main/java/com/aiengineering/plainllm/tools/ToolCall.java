package com.aiengineering.plainllm.tools;

/**
 * The model asking for a tool to be run. {@code id} links the later result to this request; {@code arguments} is JSON text
 * written by the model, so it is untrusted input.
 */
public record ToolCall(String id, String name, String arguments) {}
