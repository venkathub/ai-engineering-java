package com.aiengineering.prompt_engineering.domain.model;

/** One chat turn. {@code role} is "user" or "assistant". */
public record Msg(String role, String content) {}
