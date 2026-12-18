package com.aiengineering.llm_fundamentals.domain.model;

/** One chat turn. {@code role} is "user" or "assistant"; the system prompt is a separate field of a request. */
public record Msg(String role, String content) {}
