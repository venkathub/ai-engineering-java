package com.aiengineering.structured_output.infrastructure.springai;

import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.structured_output.domain.model.Extracted;
import com.aiengineering.structured_output.domain.model.Usage;
import com.aiengineering.structured_output.domain.port.StructuredLlm;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.List;

/**
 * <b>Adapter</b>: structured output with Spring AI's {@code BeanOutputConverter}, the same converter {@code ChatClient.entity()} uses.
 * <ul>
 *   <li><b>What</b>: the converter writes the "reply in this JSON shape" instructions and parses the reply into the record.</li>
 *   <li><b>Why the call is not here</b>: sending the request is {@link LlmChat}'s job (it follows the engine switch, applies the retired-model
 *       fallback and holds the keys). This class only owns what is special to Spring AI structured output: the format text and the parsing.</li>
 *   <li><b>Failure</b>: bad JSON from the model becomes {@code UnparseableOutput} (retryable with feedback); a failed call stays what it was.</li>
 * </ul>
 */
@Component
public class SpringAiStructuredLlm implements StructuredLlm {
    private final LlmChat llm;

    public SpringAiStructuredLlm(LlmChat llm) {
        this.llm = llm;
    }

    @Override
    public <T> Extracted<T> one(String system, String user, Class<T> type) {
        return ask(system, user, new BeanOutputConverter<>(type));
    }

    @Override
    public <T> Extracted<List<T>> many(String system, String user, Class<T> type) {
        return ask(system, user, new BeanOutputConverter<>(new ParameterizedTypeReference<List<T>>() {
            @Override
            public Type getType() {
                return new ListOf(type);
            }
        }));
    }

    private <R> Extracted<R> ask(String system, String user, BeanOutputConverter<R> converter) {
        var out = llm.complete(ChatRequest.ofUser(system + "\n\n" + converter.getFormat(), user));   // a failed call propagates unchanged
        try {
            return new Extracted<>(converter.convert(out.answer()), new Usage(out.inputTokens() == null ? 0 : out.inputTokens(),
                    out.outputTokens() == null ? 0 : out.outputTokens()));
        } catch (RuntimeException e) {
            throw JsonProblems.translate(e);
        }
    }

    /** {@code List<element>} as a runtime type: generics are erased, so the converter cannot learn the element type from {@code List<T>} itself. */
    private record ListOf(Class<?> element) implements ParameterizedType {
        @Override public Type[] getActualTypeArguments() { return new Type[]{element}; }
        @Override public Type getRawType() { return List.class; }
        @Override public Type getOwnerType() { return null; }
    }
}
