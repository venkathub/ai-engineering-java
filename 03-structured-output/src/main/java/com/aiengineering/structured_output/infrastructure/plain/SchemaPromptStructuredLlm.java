package com.aiengineering.structured_output.infrastructure.plain;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.plainllm.json.JsonReplyException;
import com.aiengineering.plainllm.json.RecordJson;
import com.aiengineering.plainllm.json.RecordSchema;
import com.aiengineering.structured_output.domain.model.Extracted;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.domain.model.Usage;
import com.aiengineering.structured_output.domain.port.StructuredLlm;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * <b>Adapter</b>: structured output WITHOUT Spring AI's converters, for the plain-Java and official-SDK engines.
 * <ul>
 *   <li><b>What</b>: appends a JSON schema (built from the Java record by {@code RecordSchema}) to the system prompt, then parses the reply
 *       with {@code RecordJson}.</li>
 *   <li><b>Why one class for two engines</b>: the lesson here is the schema-in-the-prompt technique. HOW the request travels (JDK HttpClient or
 *       the official SDK) belongs to {@link LlmChat}, which follows the engine switch, so this class never touches a client.</li>
 *   <li><b>Failure</b>: a reply that is not valid JSON for the type becomes {@link UnparseableOutput}, which the retry loop can feed back to the model.</li>
 * </ul>
 */
@Component
public class SchemaPromptStructuredLlm implements StructuredLlm {
    static final String INSTRUCTION = "\n\nReply with ONLY one JSON value that conforms to this JSON schema. "
            + "No prose before or after it and no markdown fences. Use null for any value the text does not state.\nJSON schema:\n";

    private final LlmChat llm;

    public SchemaPromptStructuredLlm(LlmChat llm) {
        this.llm = llm;
    }

    @Override
    public <T> Extracted<T> one(String system, String user, Class<T> type) {
        var out = llm.complete(ChatRequest.ofUser(system + INSTRUCTION + RecordSchema.of(type), user));
        try {
            return new Extracted<>(RecordJson.read(out.answer(), type), usage(out));
        } catch (JsonReplyException e) {
            throw new UnparseableOutput(e.getMessage());
        }
    }

    @Override
    public <T> Extracted<List<T>> many(String system, String user, Class<T> type) {
        var out = llm.complete(ChatRequest.ofUser(system + INSTRUCTION + RecordSchema.ofList(type), user));
        try {
            return new Extracted<>(RecordJson.readList(out.answer(), type), usage(out));
        } catch (JsonReplyException e) {
            throw new UnparseableOutput(e.getMessage());
        }
    }

    private static Usage usage(ChatOutcome out) {
        return new Usage(out.inputTokens() == null ? 0 : out.inputTokens(), out.outputTokens() == null ? 0 : out.outputTokens());
    }
}
