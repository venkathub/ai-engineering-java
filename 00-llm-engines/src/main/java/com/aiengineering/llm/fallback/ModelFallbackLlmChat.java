package com.aiengineering.llm.fallback;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.plainllm.model.ModelFallback;
import reactor.core.publisher.Flux;


/**
 * <b>Decorator</b> around the app's Claude chat ({@link LlmChat}): if Anthropic says the model no longer exists, switch to its successor
 * (or only suggest it, see {@code lab.models.mode}) and retry once. The same idea as {@code ModelFallbackOpenAiChat}; it wraps the engine
 * router, so Spring AI, plain Java and the official SDK are all covered.
 */
public class ModelFallbackLlmChat implements LlmChat {
    private final LlmChat delegate;
    private final ModelFallback fallback;

    public ModelFallbackLlmChat(LlmChat delegate, ModelFallback fallback) {
        this.delegate = delegate;
        this.fallback = fallback;
    }

    @Override
    public ChatOutcome complete(ChatRequest request) {
        String used = fallback.modelNow();
        try {
            return delegate.complete(request);
        } catch (RuntimeException e) {
            if (!fallback.recover(used, e)) throw e;
            return delegate.complete(request);
        }
    }

    @Override
    public Flux<StreamChunk> stream(String system, String userText) {
        return StreamRecovery.of(fallback, () -> delegate.stream(system, userText));   // the plain two-argument form goes straight through, as before
    }

    @Override
    public Flux<StreamChunk> stream(ChatRequest request) {
        return StreamRecovery.of(fallback, () -> delegate.stream(request));
    }

    @Override
    public String activeProvider() {
        return delegate.activeProvider();
    }
}
