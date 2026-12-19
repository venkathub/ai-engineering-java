package com.aiengineering.llm_fundamentals.infrastructure.openai;

import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.model.StreamChunk;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.domain.port.OpenAiChat;
import reactor.core.publisher.Flux;

/**
 * <b>Adapter</b>: a gateway that speaks the OpenAI API (OpenCode, AICredits) as one more {@link ChatProvider}.
 * <ul>
 *   <li><b>What</b>: a gateway is a middleman: one account and key, many models from many vendors, all behind the OpenAI request shape.</li>
 *   <li><b>Why</b>: so the same code reaches providers other than Anthropic and OpenAI by changing only a base URL, a key and a model name.</li>
 *   <li><b>How</b>: the {@link OpenAiChat} it holds is already routed by the engine switch, so every gateway works on all three engines.
 *       It is created only when the gateway's key is set (see {@code GatewayConfig}), so a missing key never shows as a failing row.</li>
 *   <li><b>Which models</b>: the model name is the gateway's own id (for example {@code deepseek-v4.1-flash} on OpenCode,
 *       {@code deepseek/deepseek-v4.1-flash} on AICredits). Edit it in {@code application.yml} or {@code .env} when the gateway renames it.</li>
 * </ul>
 */
public class GatewayChatProvider implements ChatProvider {
    private final String id;
    private final String displayName;
    private final String model;
    private final OpenAiChat chat;

    public GatewayChatProvider(String id, String displayName, String model, OpenAiChat chat) {
        this.id = id;
        this.displayName = displayName;
        this.model = model;
        this.chat = chat;
    }

    @Override public String id() { return id; }
    @Override public String displayName() { return displayName; }
    @Override public String model() { return model; }

    @Override
    public ChatOutcome call(String prompt) {
        return chat.call(prompt, null, null);
    }

    @Override
    public ChatOutcome call(String prompt, Double temperature, Double topP) {
        return chat.call(prompt, temperature, topP);
    }

    @Override
    public Flux<StreamChunk> stream(String prompt) {
        return chat.stream(prompt, null, null);
    }
}
