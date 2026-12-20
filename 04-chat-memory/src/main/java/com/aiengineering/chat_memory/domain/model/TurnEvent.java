package com.aiengineering.chat_memory.domain.model;

/**
 * What a streamed turn sends to the caller: many {@link Delta}s, then one {@link Result} (the turn was saved) or one {@link Problem}
 * (nothing was saved).
 */
public sealed interface TurnEvent {
    record Delta(String text) implements TurnEvent {}
    record Result(SendResult result) implements TurnEvent {}
    record Problem(String message) implements TurnEvent {}
}
