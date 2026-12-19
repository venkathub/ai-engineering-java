package com.aiengineering.prompt_engineering.infrastructure.engine;

import com.aiengineering.plainllm.engine.EngineRouter;
import com.aiengineering.plainllm.engine.EngineSwitch;
import com.aiengineering.prompt_engineering.domain.port.TemplateRenderer;
import com.aiengineering.prompt_engineering.infrastructure.plain.PlainTemplateRenderer;
import com.aiengineering.prompt_engineering.infrastructure.springai.SpringAiTemplateRenderer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.Map;

/**
 * Chooses the template engine, the one engine-dependent thing that is THIS module's topic (prompt templates).
 * <ul>
 *   <li><b>What</b>: a router that forwards {@link TemplateRenderer} calls to Spring AI's {@code PromptTemplate} or the plain renderer.</li>
 *   <li><b>Why not the model call</b>: calling the model (HTTP, SDK, keys, retries, retired models) lives in {@code 00-llm-engines}. A model
 *       problem is fixed there; this class never changes for it.</li>
 *   <li><b>Where</b>: the engine switch itself is also provided by {@code 00-llm-engines}, so one click flips both.</li>
 * </ul>
 */
@Configuration
class EngineConfig {

    /** The SDK has no template feature, so the SDK engine reuses the plain renderer (the SDK only replaces the HTTP call). */
    @Bean
    @Primary
    TemplateRenderer templateRenderer(EngineSwitch engines, SpringAiTemplateRenderer springai, PlainTemplateRenderer plain) {
        return EngineRouter.route(TemplateRenderer.class, engines, Map.of("springai", springai, "plain", plain, "sdk", plain));
    }
}
