package com.aiengineering.structured_output.infrastructure.plain;

import com.aiengineering.plainllm.json.RecordSchema;
import com.aiengineering.structured_output.domain.port.SchemaProvider;
import org.springframework.stereotype.Component;

/** The schema port from {@code RecordSchema}, a 60-line reflection walk. Compare its output with Spring AI's on the Schema tab. */
@Component
public class PlainSchemaProvider implements SchemaProvider {
    @Override
    public String jsonSchema(Class<?> type) {
        return RecordSchema.of(type);
    }

    @Override
    public String nativeSchema(Class<?> type) {
        return RecordSchema.strictOf(type);
    }
}
