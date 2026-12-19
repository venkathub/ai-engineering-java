package com.aiengineering.plainllm;

/** The answer text plus what the provider reported: token counts and why it stopped ("end_turn", "max_tokens"...). */
public record Reply(String text, long inputTokens, long outputTokens, String stopReason) {}
