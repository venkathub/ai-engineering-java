package com.aiengineering.structured_output.infrastructure.springai;

import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.domain.port.JsonCodec;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.stereotype.Component;

/** Parses with Spring AI's own {@code BeanOutputConverter}: the exact parser {@code .entity()} uses, so the lab shows real behaviour. */
@Component
public class BeanJsonCodec implements JsonCodec {
    @Override
    public <T> T read(String json, Class<T> type) {
        try {
            T value = new BeanOutputConverter<>(type).convert(json);
            if (value == null) throw new UnparseableOutput("the reply was empty or the JSON literal null");
            return value;
        } catch (UnparseableOutput e) {
            throw e;
        } catch (RuntimeException e) {
            throw new UnparseableOutput(JsonProblems.shortReason(e));
        }
    }
}
