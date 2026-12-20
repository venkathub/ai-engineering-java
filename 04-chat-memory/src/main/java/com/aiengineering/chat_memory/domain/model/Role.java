package com.aiengineering.chat_memory.domain.model;

/** Who wrote a stored message. The system prompt is not a turn: it is sent on every call and never stored or trimmed. */
public enum Role {
    USER, ASSISTANT;

    /** The spelling the provider APIs use ("user", "assistant"). */
    public String wire() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
