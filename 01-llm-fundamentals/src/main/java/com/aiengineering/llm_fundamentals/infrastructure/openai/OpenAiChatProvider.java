package com.aiengineering.llm_fundamentals.infrastructure.openai;

import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.domain.port.OpenAiChat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * <b>Adapter</b>: OpenAI as a second {@link ChatProvider}.
 * <ul>
 *   <li><b>Why</b>: "provider differences" needs a second provider; the app's own chat model stays Anthropic.</li>
 *   <li><b>How</b>: the actual call goes through the {@link OpenAiChat} port, which the engine switch routes to Spring AI, plain Java or the
 *       official OpenAI SDK. This class only names the provider (id, label, model).</li>
 * </ul>
 */
@Component
@Order(2)
public class OpenAiChatProvider implements ChatProvider {
    private final OpenAiChat chat;
    private final String model;

    public OpenAiChatProvider(OpenAiChat chat, @Value("${lab.openai-model:gpt-4o-mini}") String model) {
        this.chat = chat;
        this.model = model;
    }

    @Override public String id() { return "openai"; }

    @Override public String displayName() { return "OpenAI"; }

    @Override public String model() { return model; }

    @Override
    public ChatOutcome call(String prompt) {
        return chat.call(prompt, null, null);
    }

    @Override
    public reactor.core.publisher.Flux<com.aiengineering.llm_fundamentals.domain.model.StreamChunk> stream(String prompt) {
        return chat.stream(prompt, null, null);
    }

    @Override
    public ChatOutcome call(String prompt, Double temperature, Double topP) {
        return chat.call(prompt, temperature, topP);
    }
}
