package com.aiengineering.structured_output.infrastructure.nativeoutput;

import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.plainllm.json.JsonReplyException;
import com.aiengineering.plainllm.json.RecordJson;
import com.aiengineering.plainllm.json.RecordSchema;
import com.aiengineering.structured_output.domain.model.StreamEvent;
import com.aiengineering.structured_output.domain.model.Usage;
import com.aiengineering.structured_output.domain.port.StructuredStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>Adapter</b>: streamed provider-native structured output. The schema is sent as a request field and the reply arrives in pieces; each piece is
 * forwarded as a {@code Delta}, and only when the stream ENDS is the whole text parsed. WHY not parse earlier: a half-written JSON object is not
 * valid, and after a refusal or at the token limit even a finished-looking text may not match the schema (the stop reason is checked first).
 */
@Component
public class NativeStructuredStream implements StructuredStream {
    private static final Logger log = LoggerFactory.getLogger(NativeStructuredStream.class);
    private static final Set<String> NOT_COMPLETE = Set.of("refusal", "max_tokens", "model_context_window_exceeded");

    private final LlmChat llm;

    public NativeStructuredStream(LlmChat llm) {
        this.llm = llm;
    }

    @Override
    public Flux<StreamEvent> stream(String system, String user, Class<?> type, boolean list) {
        return Flux.defer(() -> {
            StringBuilder text = new StringBuilder();
            AtomicReference<Usage> usage = new AtomicReference<>(Usage.NONE);
            AtomicReference<String> stop = new AtomicReference<>();
            String schema = list ? RecordSchema.strictList(type) : RecordSchema.strictOf(type);
            Flux<StreamEvent> pieces = llm.stream(ChatRequest.ofUser(system, user).withSchema(schema)).concatMap(chunk -> switch (chunk) {
                case StreamChunk.Text t -> { text.append(t.text()); yield Flux.<StreamEvent>just(new StreamEvent.Delta(t.text())); }
                case StreamChunk.Usage u -> { usage.set(new Usage(u.in(), u.out())); yield Flux.<StreamEvent>empty(); }
                case StreamChunk.Stop s -> { stop.set(s.reason()); yield Flux.<StreamEvent>empty(); }
            });
            return pieces.concatWith(Flux.defer(() -> Flux.just(finish(text.toString(), stop.get(), usage.get(), type, list))))
                    .onErrorResume(e -> {
                        log.warn("structured stream failed: {}", e.toString());   // the page gets a masked message, never the upstream text
                        return Flux.just(new StreamEvent.Problem("the model call failed before the reply finished (see the server log)"));
                    });
        });
    }

    private static StreamEvent finish(String text, String stop, Usage usage, Class<?> type, boolean list) {
        String reason = stop == null ? null : stop.toLowerCase(java.util.Locale.ROOT);
        if (text.isBlank()) return new StreamEvent.Problem("the model returned no text (stop reason: " + reason + "), which can mean it declined to answer");
        if (reason != null && NOT_COMPLETE.contains(reason)) {
            return new StreamEvent.Problem("the model stopped with '" + reason + "', so its JSON may be missing or incomplete"
                    + ("refusal".equals(reason) ? " (it declined to answer)" : " (raise the token limit or shorten the input)"));
        }
        try {
            Object value = list ? RecordJson.readItems(text, type) : RecordJson.read(text, type);
            return new StreamEvent.Parsed(value, usage);
        } catch (JsonReplyException e) {
            return new StreamEvent.Problem("the finished reply did not parse: " + e.getMessage());
        }
    }
}
