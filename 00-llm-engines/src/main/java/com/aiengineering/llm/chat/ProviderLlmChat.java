package com.aiengineering.llm.chat;

import reactor.core.publisher.Flux;

/**
 * <b>Decorator</b>: sends every {@link LlmChat} call to the provider chosen on the {@link ProviderSwitch}. Each side keeps its own engine router and
 * retired-model recovery, so this class only decides WHICH of the two receives the call.
 */
public final class ProviderLlmChat implements LlmChat {
    private final ProviderSwitch provider;
    private final LlmChat anthropic;
    private final LlmChat openai;

    public ProviderLlmChat(ProviderSwitch provider, LlmChat anthropic, LlmChat openai) {
        this.provider = provider;
        this.anthropic = anthropic;
        this.openai = openai;
    }

    private LlmChat active() {
        return ProviderSwitch.OPENAI.equals(provider.current()) ? openai : anthropic;
    }

    @Override
    public ChatOutcome complete(ChatRequest request) {
        return active().complete(request);
    }

    @Override
    public Flux<StreamChunk> stream(String system, String userText) {
        return active().stream(system, userText);
    }

    @Override
    public Flux<StreamChunk> stream(ChatRequest request) {
        return active().stream(request);
    }

    @Override
    public String activeProvider() {
        return active().activeProvider();
    }
}
