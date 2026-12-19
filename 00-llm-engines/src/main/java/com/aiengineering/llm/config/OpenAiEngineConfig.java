package com.aiengineering.llm.config;

import com.aiengineering.llm.chat.OpenAiChat;
import com.aiengineering.llm.fallback.ModelFallbackOpenAiChat;
import com.aiengineering.llm.plain.PlainOpenAiChat;
import com.aiengineering.llm.sdk.SdkOpenAiChat;
import com.aiengineering.llm.springai.SpringAiOpenAiChat;
import com.aiengineering.plainllm.OpenAiChatCompletions;
import com.aiengineering.plainllm.engine.EngineRouter;
import com.aiengineering.plainllm.engine.EngineSwitch;
import com.aiengineering.plainllm.model.ModelFallback;
import com.aiengineering.plainllm.model.ModelRef;
import com.aiengineering.plainllm.model.OpenAiModels;
import com.aiengineering.sdkllm.OpenAiSdk;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.PropertySource;
import org.springframework.context.annotation.Primary;

import java.time.Duration;
import java.util.Map;

/**
 * <b>What</b>: everything needed to talk to OpenAI, the mirror of {@link AnthropicEngineConfig}. <b>Why</b>: the only file to open when an
 * OpenAI call needs fixing. <b>When</b>: only in an app that has Spring AI's OpenAI starter (module 01), so modules 02 and 03 never ask for an OpenAI key.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(name = "org.springframework.ai.openai.OpenAiChatModel")
@PropertySource("classpath:llm-engines-openai-defaults.properties")
@Import({SpringAiOpenAiChat.class, PlainOpenAiChat.class, SdkOpenAiChat.class})
class OpenAiEngineConfig {

    @Bean
    ModelRef openAiModelRef(@Value("${lab.openai-model:gpt-4o-mini}") String model, @Value("${lab.models.state-file:}") String stateFile) {
        return new ModelRef("openai", model, Settings.statePath(stateFile));
    }

    @Bean
    ModelFallback openAiModelFallback(ModelRef openAiModelRef,
                                      @Value("${spring.ai.openai.api-key:missing}") String key,
                                      @Value("${lab.openai.base-url:https://api.openai.com}") String baseUrl,
                                      @Value("${lab.models.mode:auto}") String mode,
                                      @Value("${lab.models.fallbacks.openai:}") String explicit,
                                      @Value("${lab.http.connect-timeout-ms:5000}") int connectMs,
                                      @Value("${lab.http.read-timeout-ms:60000}") int readMs) {
        var lister = new OpenAiModels(baseUrl, key, Map.of(), Duration.ofMillis(connectMs), Duration.ofMillis(readMs));
        return new ModelFallback(openAiModelRef, lister::list, Settings.split(explicit), ModelFallback.Mode.parse(mode));
    }

    @Bean
    OpenAiChatCompletions openAiChatCompletions(@Value("${spring.ai.openai.api-key:missing}") String apiKey,
                                                @Value("${lab.openai-model:gpt-4o-mini}") String model,
                                                @Value("${lab.openai.base-url:https://api.openai.com}") String baseUrl,
                                                @Value("${lab.http.connect-timeout-ms:5000}") int connectMs,
                                                @Value("${lab.http.read-timeout-ms:60000}") int readMs,
                                                @Value("${lab.http.max-attempts:3}") int attempts,
                                                @Value("${lab.http.retry-backoff-ms:400}") long backoffMs,
                                                ObservationRegistry registry, ModelRef openAiModelRef) {
        return new OpenAiChatCompletions(apiKey, model, baseUrl, Duration.ofMillis(connectMs), Duration.ofMillis(readMs), attempts, backoffMs, registry)
                .withModel(openAiModelRef);
    }

    @Bean
    OpenAiSdk openAiSdk(@Value("${spring.ai.openai.api-key:missing}") String apiKey,
                        @Value("${lab.openai-model:gpt-4o-mini}") String model,
                        @Value("${lab.openai.base-url:https://api.openai.com}") String baseUrl,
                        @Value("${lab.http.connect-timeout-ms:5000}") int connectMs,
                        @Value("${lab.http.read-timeout-ms:60000}") int readMs,
                        @Value("${lab.http.max-attempts:3}") int attempts,
                        ObservationRegistry registry, ModelRef openAiModelRef) {
        return new OpenAiSdk(apiKey, model, baseUrl, Duration.ofMillis(connectMs), Duration.ofMillis(readMs), Math.max(0, attempts - 1), registry)
                .withModel(openAiModelRef);
    }

    /** The one {@link OpenAiChat} the apps inject ({@code @Primary}). */
    @Bean
    @Primary
    OpenAiChat openAiChat(EngineSwitch engines, SpringAiOpenAiChat springai, PlainOpenAiChat plain, SdkOpenAiChat sdk,
                          ModelRef openAiModelRef, ModelFallback openAiModelFallback) {
        springai.withModel(openAiModelRef);
        OpenAiChat routed = EngineRouter.route(OpenAiChat.class, engines, Map.of("springai", springai, "plain", plain, "sdk", sdk));
        return new ModelFallbackOpenAiChat(routed, openAiModelFallback);
    }
}
