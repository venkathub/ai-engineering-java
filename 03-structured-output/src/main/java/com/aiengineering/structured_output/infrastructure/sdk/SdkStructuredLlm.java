package com.aiengineering.structured_output.infrastructure.sdk;

import com.aiengineering.structured_output.domain.model.Extracted;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.domain.model.Usage;
import com.aiengineering.structured_output.domain.port.StructuredLlm;
import com.aiengineering.plainllm.MessagesRequest;
import com.aiengineering.plainllm.Reply;
import com.aiengineering.plainllm.json.JsonReplyException;
import com.aiengineering.plainllm.json.RecordJson;
import com.aiengineering.plainllm.json.RecordSchema;
import com.aiengineering.sdkllm.AnthropicSdk;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Structured output through the OFFICIAL Anthropic Java SDK. The SDK carries the request and the reply; the schema text and the parsing are the
 * same hand-written steps as the plain engine (they live in 00-plain-llm and have nothing to do with HTTP). Selected with {@code app.llm.engine=sdk}.
 */
@Component
public class SdkStructuredLlm implements StructuredLlm {
    static final String INSTRUCTION = "\n\nReply with ONLY one JSON value that conforms to this JSON schema. "
            + "No prose before or after it and no markdown fences. Use null for any value the text does not state.\nJSON schema:\n";

    private final AnthropicSdk sdk;
    private final int maxTokens;

    public SdkStructuredLlm(AnthropicSdk sdk, @Value("${spring.ai.anthropic.chat.options.max-tokens:4096}") int maxTokens) {
        this.sdk = sdk;
        this.maxTokens = maxTokens;
    }

    @Override
    public <T> Extracted<T> one(String system, String user, Class<T> type) {
        Reply r = sdk.send(MessagesRequest.of(system + INSTRUCTION + RecordSchema.of(type), user, maxTokens));
        try {
            return new Extracted<>(RecordJson.read(r.text(), type), new Usage(r.inputTokens(), r.outputTokens()));
        } catch (JsonReplyException e) {
            throw new UnparseableOutput(e.getMessage());
        }
    }

    @Override
    public <T> Extracted<List<T>> many(String system, String user, Class<T> type) {
        Reply r = sdk.send(MessagesRequest.of(system + INSTRUCTION + RecordSchema.ofList(type), user, maxTokens));
        try {
            return new Extracted<>(RecordJson.readList(r.text(), type), new Usage(r.inputTokens(), r.outputTokens()));
        } catch (JsonReplyException e) {
            throw new UnparseableOutput(e.getMessage());
        }
    }
}
