package com.aiengineering.trace;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import org.slf4j.MDC;
import org.springframework.http.server.observation.ServerRequestObservationContext;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns every Micrometer observation (chat client, advisor, model call, embedding, vector query, tool) into a timed span in the {@link TraceStore}.
 *
 * <ul>
 *   <li><b>What</b>: one span per observation: name, nesting depth, start offset, duration and its key/value tags (model, tokens, host...).</li>
 *   <li><b>Why</b>: the UI draws these as the journey strip, the timeline and the token counters.</li>
 *   <li><b>When</b>: on observation start and stop, i.e. during the request.</li>
 *   <li><b>Where</b>: registered as a bean; Spring Boot adds it to the ObservationRegistry.</li>
 *   <li><b>Who</b>: reads the trace id from the logging MDC, or from the parent observation when work moves to another thread.</li>
 *   <li><b>Which</b>: the HTTP server observation is skipped; the request filter records the total instead.</li>
 *   <li><b>How</b>: the span is stored inside the observation context so stop() can find it again.</li>
 * </ul>
 */
class TraceSpanHandler implements ObservationHandler<Observation.Context> {

    private static final String TRACE_ID = "lab.traceId";
    private static final String SPAN = "lab.span";
    private static final String STARTED = "lab.startedNanos";

    private final TraceStore store;

    TraceSpanHandler(TraceStore store) { this.store = store; }

    @Override
    public boolean supportsContext(Observation.Context context) {
        return !(context instanceof ServerRequestObservationContext);
    }

    @Override
    public void onStart(Observation.Context ctx) {
        String traceId = MDC.get("traceId");
        int parentSpan = 0, depth = 0;
        for (var p = ctx.getParentObservation(); p != null; p = p.getContextView().getParentObservation()) {
            var view = p.getContextView();
            if (traceId == null) traceId = view.get(TRACE_ID);
            TraceStore.Span ps = view.get(SPAN);
            if (ps != null) { if (parentSpan == 0) parentSpan = ps.id; depth++; }
        }
        if (traceId == null) return;
        TraceStore.Trace trace = store.get(traceId);
        if (trace == null) return;
        if (parentSpan == 0 && "http.client.requests".equals(ctx.getName())) {
            // An HTTP step opened where no observation is current (a reactive stream whose model step lives in the reactor context): it belongs to the
            // model step that is still open in this trace, so the journal can split that call into prepare / network / finish.
            for (int i = trace.spans.size() - 1; i >= 0; i--) {
                TraceStore.Span open = trace.spans.get(i);
                if ("gen_ai.client.operation".equals(open.name) && open.durationMs < 0) { parentSpan = open.id; depth = open.depth + 1; break; }
            }
        }
        TraceStore.Span span = trace.startSpan(ctx.getName(), parentSpan, depth);
        if (span == null) return;
        ctx.put(TRACE_ID, traceId);
        ctx.put(SPAN, span);
        ctx.put(STARTED, System.nanoTime());
    }

    @Override
    public void onError(Observation.Context ctx) {
        TraceStore.Span span = ctx.get(SPAN);
        if (span != null && ctx.getError() != null) span.fail(ctx.getError().getClass().getSimpleName() + ": " + trim(ctx.getError().getMessage(), 200));
    }

    @Override
    public void onStop(Observation.Context ctx) {
        TraceStore.Span span = ctx.get(SPAN);
        Long t0 = ctx.get(STARTED);
        if (span == null || t0 == null) return;
        Map<String, String> attrs = new LinkedHashMap<>();
        ctx.getAllKeyValues().forEach(kv -> {
            if (attrs.size() < 40) attrs.put(kv.getKey(), trim(kv.getValue(), 160));
        });
        span.stop((System.nanoTime() - t0) / 1_000_000, attrs);
        recordPrompt(ctx);
    }

    /** Plain Java and SDK model calls carry their prompt in the context (key "app.prompt"); Spring AI's comes from the advisor instead. */
    @SuppressWarnings("unchecked")
    private void recordPrompt(Observation.Context ctx) {
        Object layers = ctx.get("app.prompt");
        String traceId = ctx.get(TRACE_ID);
        if (traceId == null) return;
        if (layers == null) layers = springAiModelCallLayers(ctx);   // a Spring AI model called WITHOUT a ChatClient (no advisor ran)
        if (!(layers instanceof List<?> l)) return;
        TraceStore.Trace trace = store.get(traceId);
        if (trace == null) return;
        try {
            trace.addPrompt(PromptCaptureAdvisor.fromLayers((List<Map<String, String>>) l));
        } catch (RuntimeException e) {
            // The learning view must never break the real request.
        }
    }

    /**
     * Spring AI's {@code OpenAiChatModel} is called directly (no ChatClient), so the prompt-capture advisor never sees the request. Its model observation
     * does carry the prompt, so it is read from there, only for a model call that has no chat-client ancestor (which would already have been captured
     * by the advisor: reading it twice would show a second round that never happened).
     */
    private static List<Map<String, String>> springAiModelCallLayers(Observation.Context ctx) {
        if (!(ctx instanceof org.springframework.ai.chat.observation.ChatModelObservationContext c) || c.getRequest() == null) return null;
        for (var p = ctx.getParentObservation(); p != null; p = p.getContextView().getParentObservation()) {
            if ("spring.ai.chat.client".equals(p.getContextView().getName())) return null;
        }
        var msgs = c.getRequest().getInstructions();
        int lastUser = -1;
        for (int i = 0; i < msgs.size(); i++) if (msgs.get(i) instanceof org.springframework.ai.chat.messages.UserMessage) lastUser = i;
        List<Map<String, String>> out = new java.util.ArrayList<>();
        for (int i = 0; i < msgs.size(); i++) {
            var m = msgs.get(i);
            String text = m.getText() == null ? "" : m.getText();
            if (m instanceof org.springframework.ai.chat.messages.SystemMessage) out.add(Map.of("kind", "system", "text", text));
            else if (m instanceof org.springframework.ai.chat.messages.UserMessage && i == lastUser) out.add(Map.of("kind", "you", "text", text));
            else out.add(Map.of("kind", "memory", "text", m.getMessageType().name().toLowerCase(java.util.Locale.ROOT) + ": " + text));
        }
        return out;
    }

    private static String trim(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }
}
