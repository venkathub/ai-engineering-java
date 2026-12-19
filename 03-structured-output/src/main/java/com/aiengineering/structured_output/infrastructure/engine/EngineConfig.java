package com.aiengineering.structured_output.infrastructure.engine;

import com.aiengineering.structured_output.domain.port.JsonCodec;
import com.aiengineering.structured_output.domain.port.SchemaProvider;
import com.aiengineering.structured_output.domain.port.StructuredLlm;
import com.aiengineering.structured_output.infrastructure.plain.PlainJsonCodec;
import com.aiengineering.structured_output.infrastructure.plain.PlainSchemaProvider;
import com.aiengineering.structured_output.infrastructure.plain.PlainStructuredLlm;
import com.aiengineering.structured_output.infrastructure.sdk.SdkStructuredLlm;
import com.aiengineering.structured_output.infrastructure.springai.BeanJsonCodec;
import com.aiengineering.structured_output.infrastructure.springai.BeanSchemaProvider;
import com.aiengineering.structured_output.infrastructure.springai.SpringAiStructuredLlm;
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
    StructuredLlm structuredLlm(EngineSwitch engines, SpringAiStructuredLlm springai, PlainStructuredLlm plain, SdkStructuredLlm sdk) {
        return EngineRouter.route(StructuredLlm.class, engines, Map.of("springai", springai, "plain", plain, "sdk", sdk));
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
