package com.aiengineering.llm_fundamentals.infrastructure.anthropic;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.plainllm.model.ModelRef;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * <b>Adapter</b>: the app's configured chat model, registered as a {@link ChatProvider} for the side-by-side comparison.
 * It reuses the {@link LlmChat} port, so it adds no second ChatClient. Per-request sampling is NOT offered here because
 * Spring AI drops it for Claude (use the SamplingGateway for that).
 */
@Component
@Order(1)
public class AnthropicChatProvider implements ChatProvider {
    private final LlmChat llm;
    private final ModelRef model;

    @Autowired   // two constructors: tell Spring which one it may call
    public AnthropicChatProvider(LlmChat llm, ModelRef anthropicModelRef) {
        this.llm = llm;
        this.model = anthropicModelRef;
    }

    /** For tests and plain use: a fixed model name. */
    public AnthropicChatProvider(LlmChat llm, String model) {
        this(llm, new ModelRef("anthropic", model));
    }

    @Override public String id() { return "anthropic"; }

    @Override public String displayName() { return "Anthropic"; }

    @Override public String model() { return model.get(); }
    @Override public String configuredModel() { return model.configured(); }
    @Override public String modelNotice() { return model.notice(); }
    @Override public String modelSuggestion() { return model.suggestion(); }
    @Override public void useModel(String m) { model.use(m); }
    @Override public void resetModel() { model.reset(); }

    @Override
    public ChatOutcome call(String prompt) {
        return llm.complete(ChatRequest.ofUser(null, prompt));
    }

    @Override
    public Flux<StreamChunk> stream(String prompt) {
        return llm.stream(null, prompt);
    }
}
