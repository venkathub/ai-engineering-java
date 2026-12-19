package com.aiengineering.llm_fundamentals.infrastructure.plain;

import com.aiengineering.plainllm.AnthropicMessages;
import com.aiengineering.plainllm.OpenAiChatCompletions;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Builds the framework-free Anthropic client, only when {@code app.llm.engine=plain}.
 * The API key comes from the property Spring AI also reads, so one key serves both engines. It is handed to the client and never logged.
 */
@Configuration
class PlainEngineConfig {
    @Bean
    AnthropicMessages anthropicMessages(@Value("${spring.ai.anthropic.api-key:}") String apiKey,
                                        @Value("${spring.ai.anthropic.chat.options.model}") String model,
                                        @Value("${lab.anthropic.base-url:https://api.anthropic.com}") String baseUrl,
                                        @Value("${lab.http.connect-timeout-ms:5000}") int connectMs,
                                        @Value("${lab.http.read-timeout-ms:60000}") int readMs,
                                        @Value("${lab.http.max-attempts:3}") int attempts,
                                        @Value("${lab.http.retry-backoff-ms:400}") long backoffMs,
                                        ObservationRegistry registry) {
        return new AnthropicMessages(apiKey, model, baseUrl, Duration.ofMillis(connectMs), Duration.ofMillis(readMs), attempts, backoffMs, registry);
    }

    /** OpenAI over plain HTTP. Same key property Spring AI reads ("missing" when unset, so the app still boots). */
    @Bean
    OpenAiChatCompletions openAiChatCompletions(@Value("${spring.ai.openai.api-key:missing}") String apiKey,
                                                @Value("${lab.openai-model:gpt-4o-mini}") String model,
                                                @Value("${lab.openai.base-url:https://api.openai.com}") String baseUrl,
                                                @Value("${lab.http.connect-timeout-ms:5000}") int connectMs,
                                                @Value("${lab.http.read-timeout-ms:60000}") int readMs,
                                                @Value("${lab.http.max-attempts:3}") int attempts,
                                                @Value("${lab.http.retry-backoff-ms:400}") long backoffMs,
                                                ObservationRegistry registry) {
        return new OpenAiChatCompletions(apiKey, model, baseUrl, Duration.ofMillis(connectMs), Duration.ofMillis(readMs), attempts, backoffMs, registry);
    }
}
