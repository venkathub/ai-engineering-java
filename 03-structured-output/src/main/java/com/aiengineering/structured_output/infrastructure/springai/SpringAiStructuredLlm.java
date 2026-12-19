package com.aiengineering.structured_output.infrastructure.springai;

import com.aiengineering.structured_output.domain.model.Extracted;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.domain.model.Usage;
import com.aiengineering.structured_output.domain.port.StructuredLlm;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The only class that calls {@code ChatClient...entity(...)}.
 * <b>How</b>: {@code responseEntity(type)} makes Spring AI append the JSON schema to the prompt, call the model, then parse the reply,
 * and hands back both the typed value and the raw response (for token counts). A JSON problem becomes {@link UnparseableOutput};
 * anything else (network, 401) propagates untouched so it is never mistaken for a bad reply.
 */
@Component
public class SpringAiStructuredLlm implements StructuredLlm {
    private final ChatClient client;

    public SpringAiStructuredLlm(ChatClient.Builder builder) {
        this.client = builder.build();
    }

    @Override
    public <T> Extracted<T> one(String system, String user, Class<T> type) {
        try {
            var r = client.prompt().system(system).user(user).call().responseEntity(type);
            return new Extracted<>(r.entity(), usage(r.response()));
        } catch (RuntimeException e) {
            throw JsonProblems.translate(e);
        }
    }

    @Override
    public <T> Extracted<List<T>> many(String system, String user, Class<T> type) {
        try {
            var r = client.prompt().system(system).user(user).call()
                    .responseEntity(new ParameterizedTypeReference<List<T>>() {
                        @Override
                        public java.lang.reflect.Type getType() {
                            return new ListOf(type);
                        }
                    });
            return new Extracted<>(r.entity(), usage(r.response()));
        } catch (RuntimeException e) {
            throw JsonProblems.translate(e);
        }
    }

    private static Usage usage(ChatResponse response) {
        var u = response == null || response.getMetadata() == null ? null : response.getMetadata().getUsage();
        if (u == null) return Usage.NONE;
        return new Usage(u.getPromptTokens() == null ? 0 : u.getPromptTokens(), u.getCompletionTokens() == null ? 0 : u.getCompletionTokens());
    }

    /** A real {@code List<type>} for the converter, because {@code List<T>} is erased at runtime. */
    private record ListOf(Class<?> element) implements java.lang.reflect.ParameterizedType {
        @Override public java.lang.reflect.Type[] getActualTypeArguments() { return new java.lang.reflect.Type[]{element}; }
        @Override public java.lang.reflect.Type getRawType() { return List.class; }
        @Override public java.lang.reflect.Type getOwnerType() { return null; }
    }
}
