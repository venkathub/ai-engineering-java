package com.aiengineering.llm_fundamentals.infrastructure.engine;

import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.domain.port.OpenAiChat;
import com.aiengineering.llm_fundamentals.infrastructure.openai.GatewayChatProvider;
import com.aiengineering.llm_fundamentals.infrastructure.plain.PlainOpenAiChat;
import com.aiengineering.llm_fundamentals.infrastructure.sdk.SdkOpenAiChat;
import com.aiengineering.llm_fundamentals.infrastructure.springai.SpringAiOpenAiChat;
import com.aiengineering.plainllm.OpenAiChatCompletions;
import com.aiengineering.plainllm.engine.EngineRouter;
import com.aiengineering.plainllm.engine.EngineSwitch;
import com.aiengineering.sdkllm.OpenAiSdk;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

import java.time.Duration;
import java.util.Map;

/**
 * The OpenAI-compatible gateways: OpenCode and AICredits.
 * <ul>
 *   <li><b>What</b>: each gateway becomes a {@link ChatProvider} with its own base URL, key and model, built on the same three engines
 *       (Spring AI, plain Java, official OpenAI SDK) as OpenAI itself, and routed by the same engine switch.</li>
 *   <li><b>Why here</b>: this is the one package allowed to know all three engines, and building a gateway means building one client per engine.</li>
 *   <li><b>When</b>: a gateway exists only if its key is set ({@code OPENCODE_API_KEY}, {@code AICREDITS_API_KEY}); otherwise it is simply absent.</li>
 *   <li><b>How to add another gateway</b>: copy a bean method, give it a name, a base URL (without {@code /v1}) and a key property.</li>
 * </ul>
 */
@Configuration
class GatewayConfig {
    @Bean
    @Order(3)
    @ConditionalOnExpression("!'${lab.gateways.opencode.api-key:}'.isBlank()")
    ChatProvider openCodeProvider(EngineSwitch engines, ObservationRegistry registry,
                                  @Value("${lab.gateways.opencode.api-key}") String key,
                                  @Value("${lab.gateways.opencode.model}") String model,
                                  @Value("${lab.gateways.opencode.base-url}") String baseUrl,
                                  @Value("${lab.http.connect-timeout-ms:5000}") int connectMs,
                                  @Value("${lab.http.read-timeout-ms:60000}") int readMs,
                                  @Value("${lab.http.max-attempts:3}") int attempts,
                                  @Value("${lab.http.retry-backoff-ms:400}") long backoffMs) {
        return gateway("opencode", "OpenCode", key, model, baseUrl, engines, registry, connectMs, readMs, attempts, backoffMs);
    }

    @Bean
    @Order(4)
    @ConditionalOnExpression("!'${lab.gateways.aicredits.api-key:}'.isBlank()")
    ChatProvider aiCreditsProvider(EngineSwitch engines, ObservationRegistry registry,
                                   @Value("${lab.gateways.aicredits.api-key}") String key,
                                   @Value("${lab.gateways.aicredits.model}") String model,
                                   @Value("${lab.gateways.aicredits.base-url}") String baseUrl,
                                   @Value("${lab.http.connect-timeout-ms:5000}") int connectMs,
                                   @Value("${lab.http.read-timeout-ms:60000}") int readMs,
                                   @Value("${lab.http.max-attempts:3}") int attempts,
                                   @Value("${lab.http.retry-backoff-ms:400}") long backoffMs) {
        return gateway("aicredits", "AICredits", key, model, baseUrl, engines, registry, connectMs, readMs, attempts, backoffMs);
    }

    private static ChatProvider gateway(String id, String label, String key, String model, String baseUrl, EngineSwitch engines,
                                        ObservationRegistry registry, int connectMs, int readMs, int attempts, long backoffMs) {
        var plain = new PlainOpenAiChat(new OpenAiChatCompletions(id, key, model, baseUrl, Duration.ofMillis(connectMs), Duration.ofMillis(readMs),
                attempts, backoffMs, registry));
        var sdk = new SdkOpenAiChat(new OpenAiSdk(id, key, model, baseUrl, Duration.ofMillis(connectMs), Duration.ofMillis(readMs),
                Math.max(0, attempts - 1), registry));
        // Spring AI's client appends only "/chat/completions", so its base URL must already end in /v1 (the other two clients add /v1 themselves).
        var springai = new SpringAiOpenAiChat(key, model, baseUrl.replaceAll("/+$", "") + "/v1", readMs, attempts, registry);
        OpenAiChat routed = EngineRouter.route(OpenAiChat.class, engines, Map.of("springai", springai, "plain", plain, "sdk", sdk));
        return new GatewayChatProvider(id, label, model, routed);
    }
}
