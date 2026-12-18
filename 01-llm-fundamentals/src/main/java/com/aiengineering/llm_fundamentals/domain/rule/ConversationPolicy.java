package com.aiengineering.llm_fundamentals.domain.rule;

import com.aiengineering.llm_fundamentals.domain.model.ConversationRequest;
import com.aiengineering.llm_fundamentals.domain.model.Msg;
import java.util.Set;

/**
 * Limits and checks for a caller-assembled conversation. Roles are whitelisted (the system prompt has its own field),
 * sizes are capped, and the last message must come from the user because that is what the model answers.
 */
public final class ConversationPolicy {
    public static final int MAX_MESSAGES = 12, MAX_CHARS_EACH = 8000, MAX_CHARS_TOTAL = 20000, MAX_SYSTEM = 4000, MAX_TOKENS_CAP = 8192;
    private static final Set<String> ROLES = Set.of("user", "assistant");

    private ConversationPolicy() {}

    public static void validate(ConversationRequest req) {
        if (req == null || req.messages() == null || req.messages().isEmpty()) throw new IllegalArgumentException("Add at least one message.");
        if (req.messages().size() > MAX_MESSAGES) throw new IllegalArgumentException("At most " + MAX_MESSAGES + " messages.");
        if (req.system() != null && req.system().length() > MAX_SYSTEM) throw new IllegalArgumentException("System prompt is limited to " + MAX_SYSTEM + " characters.");
        if (req.maxTokens() != null && (req.maxTokens() < 1 || req.maxTokens() > MAX_TOKENS_CAP)) throw new IllegalArgumentException("maxTokens must be 1 to " + MAX_TOKENS_CAP + ".");
        int total = req.system() == null ? 0 : req.system().length();
        for (Msg m : req.messages()) {
            if (m == null || m.role() == null || !ROLES.contains(m.role())) throw new IllegalArgumentException("Message roles must be user or assistant (the system prompt has its own field).");
            if (m.content() == null || m.content().isBlank()) throw new IllegalArgumentException("Messages cannot be empty.");
            if (m.content().length() > MAX_CHARS_EACH) throw new IllegalArgumentException("A message is limited to " + MAX_CHARS_EACH + " characters.");
            total += m.content().length();
        }
        if (total > MAX_CHARS_TOTAL) throw new IllegalArgumentException("The whole conversation is limited to " + MAX_CHARS_TOTAL + " characters.");
        if (!"user".equals(req.messages().get(req.messages().size() - 1).role())) throw new IllegalArgumentException("The last message must be from the user.");
    }
}
