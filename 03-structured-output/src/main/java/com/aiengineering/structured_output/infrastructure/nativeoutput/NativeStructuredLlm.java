package com.aiengineering.structured_output.infrastructure.nativeoutput;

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
import java.util.Set;

/**
 * <b>Adapter</b>: PROVIDER-NATIVE structured output. The schema is sent as a request field, not written into the prompt.
 * <ul>
 *   <li><b>What</b>: builds the strict schema from the record ({@link RecordSchema#strictOf}) and puts it in {@link ChatRequest#withSchema}. Each engine
 *       sends it its own way (Spring AI {@code outputSchema}, plain HTTP and the SDK as {@code output_config.format}); the provider then
 *       constrains decoding to the schema.</li>
 *   <li><b>Why</b>: a prompt only ASKS for JSON; native output GUARANTEES the shape, so fences, chatty prefixes, wrong types and missing keys cannot happen
 *       and the prompt carries no schema text.</li>
 *   <li><b>What it does NOT guarantee</b>: (1) TRUTH: a value can have the right type and still be wrong, so the rules still run; (2) a COMPLETE reply: a
 *       refusal or hitting {@code max_tokens} ends the reply early and the JSON may not match, so those stop reasons are checked first.</li>
 *   <li><b>Lists</b>: a native schema must be an object at the top, so a list travels as {@code {"items":[...]}}.</li>
 * </ul>
 */
@Component("nativeStructuredLlm")
public class NativeStructuredLlm implements StructuredLlm {
    /** Stop reasons after which the reply cannot be trusted to follow the schema (Anthropic: parse only when the reason is end_turn). */
    private static final Set<String> NOT_COMPLETE = Set.of("refusal", "max_tokens", "model_context_window_exceeded");

    private final LlmChat llm;

    public NativeStructuredLlm(LlmChat llm) {
        this.llm = llm;
    }

    @Override
    public <T> Extracted<T> one(String system, String user, Class<T> type) {
        ChatOutcome out = llm.complete(ChatRequest.ofUser(system, user).withSchema(RecordSchema.strictOf(type)));
        requireComplete(out);
        try {
            return new Extracted<>(RecordJson.read(out.answer(), type), usage(out));
        } catch (JsonReplyException e) {
            throw new UnparseableOutput(e.getMessage());
        }
    }

    @Override
    public <T> Extracted<List<T>> many(String system, String user, Class<T> type) {
        ChatOutcome out = llm.complete(ChatRequest.ofUser(system, user).withSchema(RecordSchema.strictList(type)));
        requireComplete(out);
        try {
            return new Extracted<>(RecordJson.readItems(out.answer(), type), usage(out));
        } catch (JsonReplyException e) {
            throw new UnparseableOutput(e.getMessage());
        }
    }

    private static void requireComplete(ChatOutcome out) {
        if (out.answer() == null || out.answer().isBlank()) {
            // Some engines do not surface a refusal as a stop reason; they just return no text.
            throw new UnparseableOutput("the model returned no text (stop reason: " + out.finishReason() + "), which can mean it declined to answer");
        }
        if (out.finishReason() != null && NOT_COMPLETE.contains(out.finishReason())) {
            throw new UnparseableOutput("the model stopped with '" + out.finishReason() + "', so its JSON may be missing or incomplete"
                    + ("refusal".equals(out.finishReason()) ? " (it declined to answer)" : " (raise the token limit or shorten the input)"));
        }
    }

    private static Usage usage(ChatOutcome out) {
        return new Usage(out.inputTokens() == null ? 0 : out.inputTokens(), out.outputTokens() == null ? 0 : out.outputTokens());
    }
}
