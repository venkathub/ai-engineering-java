package com.aiengineering.chat_memory.domain.model;

/** The model's answer to one request: the text, the tokens it cost and why it stopped. */
public record Reply(String text, Usage usage, String finishReason) {}
