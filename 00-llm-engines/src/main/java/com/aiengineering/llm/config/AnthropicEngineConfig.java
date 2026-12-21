package com.aiengineering.llm.config;

import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.llm.anthropic.AnthropicHttpClient;
import com.aiengineering.llm.fallback.ModelFallbackLlmChat;
import com.aiengineering.llm.plain.PlainLlmChat;
import com.aiengineering.llm.sdk.SdkLlmChat;
import com.aiengineering.llm.springai.SpringAiLlmChat;
import com.aiengineering.plainllm.AnthropicMessages;
import com.aiengineering.plainllm.engine.EngineRouter;
import com.aiengineering.plainllm.engine.EngineSwitch;
import com.aiengineering.plainllm.model.AnthropicModels;
import com.aiengineering.plainllm.model.ModelFallback;
import com.aiengineering.plainllm.model.ModelRef;
import com.aiengineering.sdkllm.AnthropicSdk;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.time.Duration;
import java.util.Map;

/**
 * <b>What</b>: everything needed to talk to Claude. The raw HTTP client (models, token counting, sampling), the chat HTTP client and the SDK client (keys, URL, timeouts, retries), the retired-model
 * holder, the three engines and the router that picks one. <b>Why</b>: the only file to open when a Claude call needs fixing or tuning.
 * <b>How</b>: all three engines read the model from one {@link ModelRef}, so a replaced model serves every engine at once.
 */
@Configuration(proxyBeanMethods = false)
@Import({SpringAiLlmChat.class, PlainLlmChat.class, SdkLlmChat.class, AnthropicHttpClient.class,
        com.aiengineering.llm.springai.SpringAiLlmToolChat.class, com.aiengineering.llm.plain.PlainLlmToolChat.class, com.aiengineering.llm.sdk.SdkLlmToolChat.class})
class AnthropicEngineConfig {

    @Bean
    ModelRef anthropicModelRef(@Value("${spring.ai.anthropic.chat.options.model}") String model, @Value("${lab.models.state-file:}") String stateFile) {
        return new ModelRef("anthropic", model, Settings.statePath(stateFile));
    }

    @Bean
    ModelFallback anthropicModelFallback(ModelRef anthropicModelRef,
                                         @Value("${spring.ai.anthropic.api-key:}") String key,
                                         @Value("${lab.anthropic.base-url:https://api.anthropic.com}") String baseUrl,
                                         @Value("${lab.models.mode:auto}") String mode,
                                         @Value("${lab.models.fallbacks.anthropic:}") String explicit,
                                         @Value("${lab.http.connect-timeout-ms:5000}") int connectMs,
                                         @Value("${lab.http.read-timeout-ms:60000}") int readMs) {
        var lister = new AnthropicModels(baseUrl, key, Duration.ofMillis(connectMs), Duration.ofMillis(readMs));
        return new ModelFallback(anthropicModelRef, lister::list, Settings.split(explicit), ModelFallback.Mode.parse(mode));
    }

    @Bean
    AnthropicMessages anthropicMessages(@Value("${spring.ai.anthropic.api-key:}") String apiKey,
                                        @Value("${spring.ai.anthropic.chat.options.model}") String model,
                                        @Value("${lab.anthropic.base-url:https://api.anthropic.com}") String baseUrl,
                                        @Value("${lab.http.connect-timeout-ms:5000}") int connectMs,
                                        @Value("${lab.http.read-timeout-ms:60000}") int readMs,
                                        @Value("${lab.http.max-attempts:3}") int attempts,
                                        @Value("${lab.http.retry-backoff-ms:400}") long backoffMs,
                                        ObservationRegistry registry, ModelRef anthropicModelRef) {
        return new AnthropicMessages(apiKey, model, baseUrl, Duration.ofMillis(connectMs), Duration.ofMillis(readMs), attempts, backoffMs, registry)
                .withModel(anthropicModelRef);
    }

    @Bean
    AnthropicSdk anthropicSdk(@Value("${spring.ai.anthropic.api-key:}") String apiKey,
                              @Value("${spring.ai.anthropic.chat.options.model}") String model,
                              @Value("${lab.anthropic.base-url:https://api.anthropic.com}") String baseUrl,
                              @Value("${lab.http.connect-timeout-ms:5000}") int connectMs,
                              @Value("${lab.http.read-timeout-ms:60000}") int readMs,
                              @Value("${lab.http.max-attempts:3}") int attempts,
                              ObservationRegistry registry, ModelRef anthropicModelRef) {
        return new AnthropicSdk(apiKey, model, baseUrl, Duration.ofMillis(connectMs), Duration.ofMillis(readMs), Math.max(0, attempts - 1), registry)
                .withModel(anthropicModelRef);
    }

    /**
     * The one {@link com.aiengineering.llm.chat.LlmToolChat} the apps inject: a model call with tools, on the selected engine. Claude only, and
     * without the retired-model recovery of the text port.
     */
    @Bean
    @Primary
    com.aiengineering.llm.chat.LlmToolChat llmToolChat(EngineSwitch engines, ModelFallback anthropicModelFallback, com.aiengineering.llm.springai.SpringAiLlmToolChat springai,
                                                      com.aiengineering.llm.plain.PlainLlmToolChat plain, com.aiengineering.llm.sdk.SdkLlmToolChat sdk) {
        springai.withModel(anthropicModelFallback.ref());
        return EngineRouter.route(com.aiengineering.llm.chat.LlmToolChat.class, engines, Map.of("springai", springai, "plain", plain, "sdk", sdk));
    }

    /** The one {@link LlmChat} the apps inject ({@code @Primary}): routes to the selected engine, and replaces a retired model once. */
    @Bean
    @Primary
    LlmChat llmChat(EngineSwitch engines, SpringAiLlmChat springai, PlainLlmChat plain, SdkLlmChat sdk, ModelFallback anthropicModelFallback,
                    com.aiengineering.llm.chat.ProviderSwitch providers,
                    org.springframework.beans.factory.ObjectProvider<com.aiengineering.llm.chat.OpenAiChat> openAi,
                    org.springframework.beans.factory.ObjectProvider<com.aiengineering.llm.chat.GatewayChats> gateways) {
        springai.withModel(anthropicModelFallback.ref());
        LlmChat routed = EngineRouter.route(LlmChat.class, engines, Map.of("springai", springai, "plain", plain, "sdk", sdk));
        LlmChat claude = new ModelFallbackLlmChat(routed, anthropicModelFallback);
        // Only an app that also has the OpenAI adapters (see OpenAiEngineConfig) can be switched to OpenAI.
        var oa = openAi.getIfAvailable();
        Map<String, LlmChat> others = new java.util.LinkedHashMap<>();
        if (oa != null) others.put(com.aiengineering.llm.chat.ProviderSwitch.OPENAI, new com.aiengineering.llm.chat.OpenAiLlmChat(oa));
        // OpenAI-compatible gateways (OpenCode, AICredits...) offered by modules 02 and 03: each is the same OpenAI port under its own id
        gateways.getIfAvailable(() -> com.aiengineering.llm.chat.GatewayChats.NONE).byId()
                .forEach((id, chat) -> others.put(id, new com.aiengineering.llm.chat.OpenAiLlmChat(chat, id)));
        return others.isEmpty() ? claude : new com.aiengineering.llm.chat.ProviderLlmChat(providers, claude, others);
    }
}
