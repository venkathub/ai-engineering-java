package com.aiengineering.plainllm;

/** One message of a conversation. {@code role} is "user" or "assistant". */
public record Turn(String role, String content) {}
