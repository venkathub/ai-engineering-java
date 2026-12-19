package com.aiengineering.structured_output.infrastructure.engine;

import com.aiengineering.structured_output.domain.port.JsonCodec;
import com.aiengineering.structured_output.domain.port.SchemaProvider;
import com.aiengineering.structured_output.domain.port.StructuredLlm;
import com.aiengineering.structured_output.infrastructure.plain.PlainJsonCodec;
import com.aiengineering.structured_output.infrastructure.plain.PlainSchemaProvider;
import com.aiengineering.structured_output.infrastructure.plain.SchemaPromptStructuredLlm;
import com.aiengineering.structured_output.infrastructure.springai.BeanJsonCodec;
import com.aiengineering.structured_output.infrastructure.springai.BeanSchemaProvider;
import com.aiengineering.structured_output.infrastructure.springai.SpringAiStructuredLlm;
import com.aiengineering.plainllm.engine.EngineRouter;
import com.aiengineering.plainllm.engine.EngineSwitch;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.Map;

/**
 * Chooses HOW structured output is produced and parsed (this module's topic), following the shared engine switch.
 * <ul>
 *   <li><b>What</b>: a router per port ({@link EngineRouter}): Spring AI converters for {@code springai}; schema-in-the-prompt for {@code plain} and {@code sdk}.</li>
 *   <li><b>Why not the model call</b>: sending the request (HTTP, SDK, keys, retries, retired models) lives in {@code 00-llm-engines}. A model
 *       problem is fixed there; nothing in this module changes for it.</li>
 * </ul>
 */
@Configuration
class EngineConfig {

    @Bean
    @Primary
    StructuredLlm structuredLlm(EngineSwitch engines, SpringAiStructuredLlm springai, SchemaPromptStructuredLlm schemaPrompt) {
        return EngineRouter.route(StructuredLlm.class, engines, Map.of("springai", springai, "plain", schemaPrompt, "sdk", schemaPrompt));
    }

    /** The SDK has no schema or parsing helper here, so the SDK engine reuses the plain codec and schema provider. */
    @Bean
    @Primary
    JsonCodec jsonCodec(EngineSwitch engines, BeanJsonCodec springai, PlainJsonCodec plain) {
        return EngineRouter.route(JsonCodec.class, engines, Map.of("springai", springai, "plain", plain, "sdk", plain));
    }

    @Bean
    @Primary
    SchemaProvider schemaProvider(EngineSwitch engines, BeanSchemaProvider springai, PlainSchemaProvider plain) {
        return EngineRouter.route(SchemaProvider.class, engines, Map.of("springai", springai, "plain", plain, "sdk", plain));
    }
}
