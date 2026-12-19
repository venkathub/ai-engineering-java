package com.aiengineering.llm.chat;

import java.util.List;

/**
 * What the application asks an LLM to do. Every option is optional: {@code system} (rules), {@code maxTokens} (answer cap),
 * {@code temperature}. An adapter applies what its provider supports.
 */
public record ChatRequest(String system, List<Msg> messages, Integer maxTokens, Double temperature) {
    /** Without a temperature: the provider's default applies. */
    public ChatRequest(String system, List<Msg> messages, Integer maxTokens) {
        this(system, messages, maxTokens, null);
    }

    public static ChatRequest ofUser(String system, String text) {
        return new ChatRequest(system, List.of(new Msg("user", text)), null, null);
    }
}
