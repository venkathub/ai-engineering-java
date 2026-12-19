package com.aiengineering.llm_fundamentals.infrastructure.anthropic;

import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.model.ChatRequest;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.domain.port.LlmChat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * <b>Adapter</b>: the app's configured chat model, registered as a {@link ChatProvider} for the side-by-side comparison.
 * It reuses the {@link LlmChat} port, so it adds no second ChatClient. Per-request sampling is NOT offered here because
 * Spring AI drops it for Claude (use the SamplingGateway for that).
 */
@Component
@Order(1)
public class AnthropicChatProvider implements ChatProvider {
    private final LlmChat llm;
    private final String model;

    public AnthropicChatProvider(LlmChat llm, @Value("${spring.ai.anthropic.chat.options.model}") String model) {
        this.llm = llm;
        this.model = model;
    }

    @Override public String id() { return "anthropic"; }

    @Override public String displayName() { return "Anthropic"; }

    @Override public String model() { return model; }

    @Override
    public ChatOutcome call(String prompt) {
        return llm.complete(ChatRequest.ofUser(null, prompt));
    }

    @Override
    public reactor.core.publisher.Flux<com.aiengineering.llm_fundamentals.domain.model.StreamChunk> stream(String prompt) {
        return llm.stream(null, prompt);
    }
}
