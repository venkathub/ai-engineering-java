package com.aiengineering.llm.chat;

import reactor.core.publisher.Flux;

/** {@link LlmChat} over the OpenAI port: lets the services written against {@code LlmChat} run on OpenAI unchanged. */
public final class OpenAiLlmChat implements LlmChat {
    private final OpenAiChat openai;

    public OpenAiLlmChat(OpenAiChat openai) {
        this.openai = openai;
    }

    @Override
    public ChatOutcome complete(ChatRequest request) {
        return openai.complete(request);
    }

    @Override
    public Flux<StreamChunk> stream(ChatRequest request) {
        return openai.stream(request);
    }

    @Override
    public String activeProvider() {
        return "openai";
    }
}
