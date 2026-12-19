package com.aiengineering.llm_fundamentals.infrastructure.sdk;

import com.aiengineering.sdkllm.AnthropicSdk;
import com.aiengineering.sdkllm.OpenAiSdk;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Builds the official-SDK client ({@code 00-sdk-llm}). It always exists so the engine can be switched at runtime; the SDK itself connects
 * lazily, so the app still boots without a key. The key is the one Spring AI reads, handed over and never logged.
 */
@Configuration
class SdkEngineConfig {
    @Bean
    AnthropicSdk anthropicSdk(@Value("${spring.ai.anthropic.api-key:}") String apiKey,
                              @Value("${spring.ai.anthropic.chat.options.model}") String model,
                              @Value("${lab.anthropic.base-url:https://api.anthropic.com}") String baseUrl,
                              @Value("${lab.http.connect-timeout-ms:5000}") int connectMs,
                              @Value("${lab.http.read-timeout-ms:60000}") int readMs,
                              @Value("${lab.http.max-attempts:3}") int attempts,
                              ObservationRegistry registry) {
        return new AnthropicSdk(apiKey, model, baseUrl, Duration.ofMillis(connectMs), Duration.ofMillis(readMs), Math.max(0, attempts - 1), registry);
    }

    @Bean
    OpenAiSdk openAiSdk(@Value("${spring.ai.openai.api-key:missing}") String apiKey,
                        @Value("${lab.openai-model:gpt-4o-mini}") String model,
                        @Value("${lab.openai.base-url:https://api.openai.com}") String baseUrl,
                        @Value("${lab.http.connect-timeout-ms:5000}") int connectMs,
                        @Value("${lab.http.read-timeout-ms:60000}") int readMs,
                        @Value("${lab.http.max-attempts:3}") int attempts,
                        ObservationRegistry registry) {
        return new OpenAiSdk(apiKey, model, baseUrl, Duration.ofMillis(connectMs), Duration.ofMillis(readMs), Math.max(0, attempts - 1), registry);
    }
}
