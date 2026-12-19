package com.aiengineering.llm.chat;

import reactor.core.publisher.Flux;

/**
 * <b>Decorator</b>: sends every {@link LlmChat} call to the provider chosen on the {@link ProviderSwitch}. Each side keeps its own engine router and
 * retired-model recovery, so this class only decides WHICH of the two receives the call.
 */
public final class ProviderLlmChat implements LlmChat {
    private final ProviderSwitch provider;
    private final LlmChat anthropic;
    private final java.util.Map<String, LlmChat> others;

    public ProviderLlmChat(ProviderSwitch provider, LlmChat anthropic, LlmChat openai) {
        this(provider, anthropic, java.util.Map.of(ProviderSwitch.OPENAI, openai));
    }

    /** @param others every provider other than Claude, by the id the switch uses ({@code openai}, {@code opencode}, ...) */
    public ProviderLlmChat(ProviderSwitch provider, LlmChat anthropic, java.util.Map<String, LlmChat> others) {
        this.provider = provider;
        this.anthropic = anthropic;
        this.others = java.util.Map.copyOf(others);
    }

    private LlmChat active() {
        return others.getOrDefault(provider.current(), anthropic);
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
