package com.aiengineering.llm_fundamentals.domain.port;

import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;

/**
 * <b>Port</b>: one named LLM provider that can answer a prompt. The comparison and sampling use cases work with
 * whatever providers are registered, so a third provider is one new adapter and no other change.
 */
public interface ChatProvider {
    String id();

    String displayName();

    String model();

    ChatOutcome call(String prompt);

    /** Per-request sampling. Only providers that can really apply it override this. */
    default ChatOutcome call(String prompt, Double temperature, Double topP) {
        throw new UnsupportedOperationException(displayName() + " is not set up for per-request sampling here.");
    }
}
