package com.aiengineering.llm_fundamentals.domain.port;

import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.model.StreamChunk;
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
}
