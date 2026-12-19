package com.aiengineering.llm.chat;

import reactor.core.publisher.Flux;

/**
 * <b>Port</b>: one OpenAI chat call. It exists so the OpenAI provider can be served by Spring AI, plain Java or the official OpenAI SDK
 * (the engine switch picks one per call) without the provider, the services or the page knowing which.
 * The model name comes from {@code lab.openai-model}, set once in each adapter.
 */
public interface OpenAiChat {
    /** @param temperature null = provider default; @param topP null = provider default */
    ChatOutcome call(String prompt, Double temperature, Double topP);

    /** The same call, delivered as it is produced: text pieces, then one usage chunk when the provider reports token counts. */
    Flux<StreamChunk> stream(String prompt, Double temperature, Double topP);

    /**
     * The full request (system text, turns, output cap, strict JSON schema): what modules 02 and 03 send. Input tokens in the outcome EXCLUDE cached ones,
     * which are reported separately, the same meaning as on the Claude path. OpenAI caches long prompts by itself, so {@code cache} needs no action.
     */
    default ChatOutcome complete(ChatRequest request) {
        throw new UnsupportedOperationException("this OpenAI adapter does not take a full request");
    }

    /** {@link #complete} as a stream; with a schema a {@link StreamChunk.Stop} follows the text. */
    default Flux<StreamChunk> stream(ChatRequest request) {
        throw new UnsupportedOperationException("this OpenAI adapter does not stream a full request");
    }
}
