package com.aiengineering.llm.chat;

import reactor.core.publisher.Flux;

/**
 * <b>Port</b>: "talk to the app's configured chat model".
 * <ul>
 *   <li><b>Why</b>: the application layer must not know which SDK or provider is behind it.</li>
 *   <li><b>Implemented by</b>: {@code SpringAiLlmChat}, {@code PlainLlmChat}, {@code SdkLlmChat} in this module; the app injects the router that picks one.</li>
 *   <li><b>Minimal fakes</b>: only {@link #complete} is required, so a test double stays three lines long.</li>
 * </ul>
 */
public interface LlmChat {
    ChatOutcome complete(ChatRequest request);

    /** Text pieces as the provider produces them, then one {@link StreamChunk.Usage} if the provider reports it. */
    default Flux<StreamChunk> stream(String system, String userText) {
        return stream(ChatRequest.ofUser(system, userText));
    }

    /** The same, for a full request (a schema, for streamed structured output). With a schema a {@link StreamChunk.Stop} follows the text. */
    default Flux<StreamChunk> stream(ChatRequest request) {
        throw new UnsupportedOperationException(activeProvider() + " does not stream");
    }

    /** Short name of the active provider implementation, for the lab page. */
    default String activeProvider() {
        return getClass().getSimpleName();
    }
}
