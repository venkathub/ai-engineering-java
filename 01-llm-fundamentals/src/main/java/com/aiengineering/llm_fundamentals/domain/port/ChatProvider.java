package com.aiengineering.llm_fundamentals.domain.port;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.StreamChunk;
import reactor.core.publisher.Flux;

/**
 * <b>Port</b>: one named LLM provider that can answer a prompt. The comparison and sampling use cases work with
 * whatever providers are registered, so a third provider is one new adapter and no other change.
 */
public interface ChatProvider {
    String id();

    String displayName();

    /** The model in use right now. It differs from {@link #configuredModel()} only after a retired model was replaced. */
    String model();

    /** The model the configuration asks for. */
    default String configuredModel() { return model(); }

    /** Why {@link #model()} differs from the configured one (a retired model was replaced), or null. */
    default String modelNotice() { return null; }

    /** A replacement that was proposed for a retired model but not applied (suggest mode), or null. */
    default String modelSuggestion() { return null; }

    /** Use this model from now on (for example to accept a suggestion). Providers with a fixed model refuse. */
    default void useModel(String model) { throw new IllegalArgumentException(displayName() + " does not support changing its model at runtime."); }

    /** Back to the configured model and forget any remembered replacement. */
    default void resetModel() { }

    ChatOutcome call(String prompt);

    /** Streams the answer to one prompt. Providers that cannot stream here say so. */
    default Flux<StreamChunk> stream(String prompt) {
        throw new UnsupportedOperationException(displayName() + " is not set up for streaming here.");
    }

    /** Per-request sampling. Only providers that can really apply it override this. */
    default ChatOutcome call(String prompt, Double temperature, Double topP) {
        throw new UnsupportedOperationException(displayName() + " is not set up for per-request sampling here.");
    }
}
