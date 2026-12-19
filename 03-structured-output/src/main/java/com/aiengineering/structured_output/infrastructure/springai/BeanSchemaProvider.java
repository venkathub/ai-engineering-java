package com.aiengineering.structured_output.infrastructure.springai;

import com.aiengineering.structured_output.domain.port.SchemaProvider;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.stereotype.Component;

/** The schema Spring AI appends to the prompt, produced by the same {@code BeanOutputConverter}. */
@Component
public class BeanSchemaProvider implements SchemaProvider {
    @Override
    public String jsonSchema(Class<?> type) {
        return new BeanOutputConverter<>(type).getJsonSchema();
    }

    /** The native form is the same whichever engine answers: the provider's grammar takes one strict dialect, not Spring AI's converter output. */
    @Override
    public String nativeSchema(Class<?> type) {
        return com.aiengineering.plainllm.json.RecordSchema.strictOf(type);
    }
}
