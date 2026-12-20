package com.aiengineering.chat_memory.domain.model;

/** One stored message of a conversation. A model "remembers" only the turns your code sends again. */
public record Turn(Role role, String text) {
    public static Turn user(String text) { return new Turn(Role.USER, text); }
    public static Turn assistant(String text) { return new Turn(Role.ASSISTANT, text); }
}
