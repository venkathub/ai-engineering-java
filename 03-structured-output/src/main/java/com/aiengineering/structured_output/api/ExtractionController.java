package com.aiengineering.structured_output.api;

import com.aiengineering.structured_output.application.ActionItemService;
import com.aiengineering.structured_output.application.InvoiceService;
import com.aiengineering.structured_output.application.StreamingExtractionService;
import com.aiengineering.structured_output.application.TriageService;
import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.Outcome;
import com.aiengineering.structured_output.domain.model.StreamEvent;
import com.aiengineering.structured_output.domain.model.StructuredMode;
import com.aiengineering.structured_output.domain.model.Triage;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import reactor.core.publisher.Flux;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The three typed-extraction endpoints. Each costs 1 model call, or 2 when {@code retry} is true and the first answer broke a rule.
 * <ul>
 *   <li>{@code POST /extract}: invoice text to {@code InvoiceData}.</li>
 *   <li>{@code POST /triage}: a support message to two enums and a summary.</li>
 *   <li>{@code POST /actions}: meeting notes to a list of action items.</li>
 * </ul>
 * {@code mode} is optional: {@code "prompt"} (default: the schema is written into the prompt) or {@code "native"} (the provider enforces the schema). A
 * wrong value is a 400. {@code retry} is optional (missing means false). Boxed Boolean on purpose: a primitive would make a missing field a 400.
 */
@RestController
public class ExtractionController {
    public record ExtractRequest(String text, Boolean retry, String mode) {}
    public record TriageRequest(String message, Boolean retry, String mode) {}
    public record ActionsRequest(String notes, Boolean retry, String mode) {}

    private final InvoiceService invoices;
    private final TriageService triage;
    private final ActionItemService actions;
    private final StreamingExtractionService streaming;

    public ExtractionController(InvoiceService invoices, TriageService triage, ActionItemService actions, StreamingExtractionService streaming) {
        this.invoices = invoices;
        this.triage = triage;
        this.actions = actions;
        this.streaming = streaming;
    }

    @PostMapping("/extract")
    public Outcome<InvoiceData> extract(@RequestBody ExtractRequest r) {
        return invoices.extract(r.text(), Boolean.TRUE.equals(r.retry()), StructuredMode.parse(r.mode()));
    }

    @PostMapping("/triage")
    public Outcome<Triage> triage(@RequestBody TriageRequest r) {
        return triage.triage(r.message(), Boolean.TRUE.equals(r.retry()), StructuredMode.parse(r.mode()));
    }

    @PostMapping("/actions")
    public Outcome<List<ActionItem>> actions(@RequestBody ActionsRequest r) {
        return actions.extract(r.notes(), Boolean.TRUE.equals(r.retry()), StructuredMode.parse(r.mode()));
    }

    // ------------------------------------------------------------------ streamed (always provider-native)

    /**
     * The same three use cases, streamed: server-sent events {@code delta} ({@code {"text":...}}, a fragment of JSON), then one {@code result}
     * ({@code value, violations, valid, usage, attempts}) or one {@code problem} ({@code message}). Always provider-native (only that path has JSON
     * worth streaming); the rules run when the stream ends. With {@code retry: true} a rule failure sends a {@code retry} event ({@code violations, usage})
     * and a second stream follows (its {@code delta}s replace the first attempt's text); {@code usage} in the result is the sum. A bad request is a plain
     * 400 before any event is sent.
     */
    @PostMapping(value = "/extract/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<Map<String, Object>>> extractStream(@RequestBody ExtractRequest r) {
        return events(streaming.invoice(r.text(), Boolean.TRUE.equals(r.retry())));
    }

    @PostMapping(value = "/triage/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<Map<String, Object>>> triageStream(@RequestBody TriageRequest r) {
        return events(streaming.triage(r.message(), Boolean.TRUE.equals(r.retry())));
    }

    @PostMapping(value = "/actions/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<Map<String, Object>>> actionsStream(@RequestBody ActionsRequest r) {
        return events(streaming.actions(r.notes(), Boolean.TRUE.equals(r.retry())));
    }

    static Flux<ServerSentEvent<Map<String, Object>>> events(Flux<StreamEvent> in) {
        return in.map(e -> switch (e) {
            case StreamEvent.Delta d -> sse("delta", Map.of("text", d.text()));
            case StreamEvent.Result x -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("value", x.value());
                m.put("violations", x.violations());
                m.put("valid", x.valid());
                m.put("usage", x.usage());
                m.put("attempts", x.attempts());
                yield sse("result", m);
            }
            case StreamEvent.Retry r -> sse("retry", Map.of("violations", r.violations(), "usage", r.usage()));
            case StreamEvent.Problem p -> sse("problem", Map.of("message", p.message()));
            case StreamEvent.Parsed p -> sse("problem", Map.of("message", "internal: unparsed event leaked"));   // the service always converts it
        });
    }

    private static ServerSentEvent<Map<String, Object>> sse(String name, Map<String, Object> data) {
        return ServerSentEvent.<Map<String, Object>>builder(data).event(name).build();
    }
}
