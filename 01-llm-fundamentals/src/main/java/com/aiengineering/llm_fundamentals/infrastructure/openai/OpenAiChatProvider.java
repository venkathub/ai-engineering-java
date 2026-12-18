package com.aiengineering.llm_fundamentals.infrastructure.openai;

import io.micrometer.observation.ObservationRegistry;
import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.infrastructure.springai.ChatResponses;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * <b>Adapter</b>: OpenAI as a second {@link ChatProvider}.
 *
 * <ul>
 *   <li><b>Why</b>: "provider differences" needs a second provider; the app's own chat model stays Anthropic.</li>
 *   <li><b>Who</b>: needs a valid {@code OPENAI_API_KEY}. A missing/expired key surfaces as an error on THIS provider only.</li>
 *   <li><b>Which</b>: the model comes from {@code lab.openai-model}. Per-request options REPLACE the model default, so every
 *       options object here sets {@code model(...)} (otherwise Spring AI falls back to its own default model).</li>
 *   <li><b>How</b>: an {@link OpenAiChatModel} built lazily on first use, wired to the shared observation registry so its
 *       calls appear in the same trace as everything else.</li>
 * </ul>
 */
@Component
@Order(2)
public class OpenAiChatProvider implements ChatProvider {
    private final String key;
    private final String model;
    private final ObservationRegistry registry;
    private final java.time.Duration readTimeout;
    private final int retries;
    private volatile OpenAiChatModel chatModel;

    public OpenAiChatProvider(@Value("${spring.ai.openai.api-key:missing}") String key,
                              @Value("${lab.openai-model:gpt-4o-mini}") String model,
                              @Value("${lab.http.read-timeout-ms:60000}") int readTimeoutMs,
                              @Value("${lab.http.max-attempts:3}") int maxAttempts,
                              ObservationRegistry registry) {
        this.readTimeout = java.time.Duration.ofMillis(readTimeoutMs);
        this.retries = Math.max(0, maxAttempts - 1);
        this.key = key;
        this.model = model;
        this.registry = registry;
    }

    @Override public String id() { return "openai"; }

    @Override public String displayName() { return "OpenAI"; }

    @Override public String model() { return model; }

    @Override
    public ChatOutcome call(String prompt) {
        return ChatResponses.toOutcome(chatModel().call(new Prompt(prompt)));
    }

    @Override
    public ChatOutcome call(String prompt, Double temperature, Double topP) {
        var options = OpenAiChatOptions.builder().model(model);
        if (temperature != null) options.temperature(temperature);
        if (topP != null) options.topP(topP);
        return ChatResponses.toOutcome(chatModel().call(new Prompt(prompt, options.build())));
    }

    private OpenAiChatModel chatModel() {
        if (key == null || key.isBlank() || "missing".equals(key)) {
            throw new IllegalStateException("OPENAI_API_KEY is not set in .env");
        }
        if (chatModel == null) {
            chatModel = OpenAiChatModel.builder()
                    .options(OpenAiChatOptions.builder().apiKey(key).model(model).timeout(readTimeout).maxRetries(retries).build())
                    .observationRegistry(registry)
                    .build();
        }
        return chatModel;
    }
}
