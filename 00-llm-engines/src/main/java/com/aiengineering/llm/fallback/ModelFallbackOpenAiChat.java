package com.aiengineering.llm.fallback;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.llm.chat.OpenAiChat;
import com.aiengineering.plainllm.model.ModelFallback;
import reactor.core.publisher.Flux;


/**
 * <b>Decorator</b> around an {@link OpenAiChat}: if the provider says the model no longer exists, switch to its successor and retry once.
 * <ul>
 *   <li><b>Why here</b>: it wraps the engine router, so the same recovery covers Spring AI, plain Java and the official SDK, for OpenAI and
 *       for every OpenAI-compatible gateway, and no engine needs its own copy.</li>
 *   <li><b>When</b>: only after a failure that clearly means "unknown model" (see {@code ModelGone}). Any other error passes through untouched.</li>
 *   <li><b>Streams</b>: a retired model fails before the first piece of text, so a stream is retried only if nothing was emitted yet;
 *       a stream that already produced text is never restarted (the reader would see duplicated words), but the model is still replaced
 *       for the next request (see {@link StreamRecovery}).</li>
 * </ul>
 */
public class ModelFallbackOpenAiChat implements OpenAiChat {
    private final OpenAiChat delegate;
    private final ModelFallback fallback;

    public ModelFallbackOpenAiChat(OpenAiChat delegate, ModelFallback fallback) {
        this.delegate = delegate;
        this.fallback = fallback;
    }

    @Override
    public ChatOutcome call(String prompt, Double temperature, Double topP) {
        String used = fallback.modelNow();
        try {
            return delegate.call(prompt, temperature, topP);
        } catch (RuntimeException e) {
            if (!fallback.recover(used, e)) throw e;
            return delegate.call(prompt, temperature, topP);          // once: the model reference now points at the successor
        }
    }

    @Override
    public ChatOutcome complete(com.aiengineering.llm.chat.ChatRequest request) {
        String used = fallback.modelNow();
        try {
            return delegate.complete(request);
        } catch (RuntimeException e) {
            if (!fallback.recover(used, e)) throw e;
            return delegate.complete(request);
        }
    }

    @Override
    public Flux<StreamChunk> stream(com.aiengineering.llm.chat.ChatRequest request) {
        return StreamRecovery.of(fallback, () -> delegate.stream(request));
    }

    @Override
    public Flux<StreamChunk> stream(String prompt, Double temperature, Double topP) {
        return StreamRecovery.of(fallback, () -> delegate.stream(prompt, temperature, topP));
    }
}
