package com.aiengineering.structured_output.infrastructure.plain;

import com.aiengineering.plainllm.json.JsonReplyException;
import com.aiengineering.plainllm.json.RecordJson;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.domain.port.JsonCodec;
import org.springframework.stereotype.Component;

/** The {@link JsonCodec} port on plain Jackson ({@code RecordJson}) instead of Spring AI's {@code BeanOutputConverter}. */
@Component
public class PlainJsonCodec implements JsonCodec {
    @Override
    public <T> T read(String json, Class<T> type) {
        try {
            return RecordJson.read(json, type);
        } catch (JsonReplyException e) {
            throw new UnparseableOutput(e.getMessage());
        }
    }
}
