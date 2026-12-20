package com.aiengineering.chat_memory.domain.model;

/**
 * The choices for one turn, already validated. {@code window} counts messages (used by window, summary and springai); {@code budget}
 * counts estimated tokens (used by tokens).
 */
public record TurnOptions(boolean memory, Strategy strategy, int window, int budget) {}
