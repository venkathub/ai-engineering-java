package com.aiengineering.llm_fundamentals.domain.port;

import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.model.ChatRequest;
import com.aiengineering.llm_fundamentals.domain.model.StreamChunk;
import reactor.core.publisher.Flux;

/**
 * <b>Port</b>: "talk to the app's configured chat model".
 * <ul>
 *   <li><b>Why</b>: the application layer must not know which SDK or provider is behind it.</li>
 *   <li><b>Implemented by</b>: {@code infrastructure.springai.SpringAiLlmChat} (Spring AI ChatClient).</li>
 * </ul>
 */
public interface LlmChat {
    ChatOutcome complete(ChatRequest request);

    /** Text pieces as the provider produces them, then one {@link StreamChunk.Usage} if the provider reports it. */
    Flux<StreamChunk> stream(String system, String userText);

    /** Short name of the active provider implementation, for the lab page. */
    String activeProvider();
}
