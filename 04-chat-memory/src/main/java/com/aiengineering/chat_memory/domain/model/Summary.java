package com.aiengineering.chat_memory.domain.model;

/**
 * The running summary of a conversation's older turns. {@code coveredMessages} says how many stored messages, counted from the oldest,
 * it stands for: those are no longer sent word for word. The messages themselves stay in the store.
 */
public record Summary(String text, int coveredMessages) {
    public static final Summary NONE = new Summary(null, 0);

    public boolean present() {
        return text != null && !text.isBlank() && coveredMessages > 0;
    }
}
