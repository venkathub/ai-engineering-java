package com.aiengineering.structured_output.infrastructure.plain;

import com.aiengineering.plainllm.AnthropicMessages;
import com.aiengineering.plainllm.MessagesRequest;
import com.aiengineering.plainllm.Reply;
import com.aiengineering.plainllm.json.JsonReplyException;
import com.aiengineering.plainllm.json.RecordJson;
import com.aiengineering.plainllm.json.RecordSchema;
import com.aiengineering.structured_output.domain.model.Extracted;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.domain.model.Usage;
import com.aiengineering.structured_output.domain.port.StructuredLlm;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Structured output WITHOUT Spring AI, in four visible steps: (1) build a JSON schema from the record, (2) append it to the system prompt
 * with "reply with JSON only", (3) call the model, (4) parse the text with Jackson. This is what {@code .responseEntity()} does for you.
 * Active when {@code app.llm.engine=plain}.
 * <b>Difference to know</b>: the instruction wording is ours, not Spring AI's, so replies can differ slightly between the two engines.
 */
@Component
public class PlainStructuredLlm implements StructuredLlm {
    static final String INSTRUCTION = "\n\nReply with ONLY one JSON value that conforms to this JSON schema. "
            + "No prose before or after it and no markdown fences. Use null for any value the text does not state.\nJSON schema:\n";

    private final AnthropicMessages client;
    private final int maxTokens;

    public PlainStructuredLlm(AnthropicMessages client, @Value("${spring.ai.anthropic.chat.options.max-tokens:4096}") int maxTokens) {
        this.client = client;
        this.maxTokens = maxTokens;
    }

    @Override
    public <T> Extracted<T> one(String system, String user, Class<T> type) {
        Reply r = client.send(MessagesRequest.of(system + INSTRUCTION + RecordSchema.of(type), user, maxTokens));
        try {
            return new Extracted<>(RecordJson.read(r.text(), type), new Usage(r.inputTokens(), r.outputTokens()));
        } catch (JsonReplyException e) {
            throw new UnparseableOutput(e.getMessage());
        }
    }

    @Override
    public <T> Extracted<List<T>> many(String system, String user, Class<T> type) {
        Reply r = client.send(MessagesRequest.of(system + INSTRUCTION + RecordSchema.ofList(type), user, maxTokens));
        try {
            return new Extracted<>(RecordJson.readList(r.text(), type), new Usage(r.inputTokens(), r.outputTokens()));
        } catch (JsonReplyException e) {
            throw new UnparseableOutput(e.getMessage());
        }
    }
}
