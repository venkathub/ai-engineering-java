package com.aiengineering.chat_memory.domain.model;

import java.util.List;

/** Everything stored for one conversation, oldest first, with a token estimate of what resending all of it would cost. */
public record History(String conversationId, String user, List<Turn> messages, int count, int estimatedTokens, String store) {
    public History {
        messages = List.copyOf(messages);
    }
}
