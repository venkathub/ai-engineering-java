package com.aiengineering.prompt_engineering.infrastructure.engine;

import com.aiengineering.prompt_engineering.domain.port.LlmChat;
import com.aiengineering.prompt_engineering.domain.port.TemplateRenderer;
import com.aiengineering.prompt_engineering.infrastructure.plain.PlainLlmChat;
import com.aiengineering.prompt_engineering.infrastructure.plain.PlainTemplateRenderer;
import com.aiengineering.prompt_engineering.infrastructure.sdk.SdkLlmChat;
import com.aiengineering.prompt_engineering.infrastructure.springai.SpringAiLlmChat;
import com.aiengineering.prompt_engineering.infrastructure.springai.SpringAiTemplateRenderer;
import com.aiengineering.plainllm.engine.EngineRouter;
import com.aiengineering.plainllm.engine.EngineSwitch;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.Map;

/**
 * The only place that knows all three engines. It turns "three adapters per port" into ONE port the rest of the app injects.
 * <ul>
 *   <li><b>What</b>: for each port, a router ({@link EngineRouter}) that forwards every call to the engine selected at that moment.</li>
 *   <li><b>Why</b>: services keep asking for the port ({@code @Primary} wins) and never learn which engine answered; switching needs no restart.</li>
 *   <li><b>Where</b>: {@code infrastructure/engine} may import the three engine packages; the engine packages may not import each other.</li>
 * </ul>
 */
@Configuration
class EngineConfig {

    /** One switch for the whole app. The start value is {@code app.llm.engine} (env LLM_ENGINE); the page can change it at runtime. */
    @Bean
    EngineSwitch engineSwitch(@Value("${app.llm.engine:springai}") String initial) {
        return new EngineSwitch(EngineSwitch.ALL, initial);
    }

    @Bean
    @Primary
    LlmChat llmChat(EngineSwitch engines, SpringAiLlmChat springai, PlainLlmChat plain, SdkLlmChat sdk) {
        return EngineRouter.route(LlmChat.class, engines, Map.of("springai", springai, "plain", plain, "sdk", sdk));
    }

    /** The SDK has no template feature, so the SDK engine reuses the plain renderer (the SDK only replaces the HTTP call). */
    @Bean
    @Primary
    TemplateRenderer templateRenderer(EngineSwitch engines, SpringAiTemplateRenderer springai, PlainTemplateRenderer plain) {
        return EngineRouter.route(TemplateRenderer.class, engines, Map.of("springai", springai, "plain", plain, "sdk", plain));
    }
}
