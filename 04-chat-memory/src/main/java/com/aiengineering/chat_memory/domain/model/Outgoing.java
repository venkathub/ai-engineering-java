package com.aiengineering.chat_memory.domain.model;

import java.util.List;

/**
 * Exactly what one model call would carry, built without calling the model.
 * {@code messages} is the kept history followed by the new user message; {@code estimatedTokens} covers the system prompt and all of them
 * (an estimate: the provider's real count comes back in {@link Usage} after a call).
 */
public record Outgoing(String conversationId, String user, boolean memory, String system, List<Turn> messages,
                       int storedMessages, int historySent, int historyDropped, int window, int estimatedTokens) {
    public Outgoing {
        messages = List.copyOf(messages);
    }
}
