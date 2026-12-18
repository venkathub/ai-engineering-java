package com.aiengineering.trace;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Keeps the last few requests' traces in memory so the lab UI can draw them.
 *
 * <ul>
 *   <li><b>What</b>: per request (by trace id) a list of spans (timed steps) and prompt snapshots (what the model received).</li>
 *   <li><b>Why</b>: the console log is great for you in IntelliJ; the browser UI needs the same facts as JSON.</li>
 *   <li><b>When</b>: filled while a request runs, readable right after it finishes.</li>
 *   <li><b>Where</b>: JVM memory only. Nothing is written to disk and it is lost on restart.</li>
 *   <li><b>Who</b>: written by {@link TraceSpanHandler}, {@link PromptCaptureAdvisor} and {@link RequestTraceFilter}; read by {@link TraceController}.</li>
 *   <li><b>Which</b>: newest 50 requests, at most 500 spans each, text capped, so memory stays bounded.</li>
 *   <li><b>How</b>: a size-limited LinkedHashMap; spans are appended with thread-safe lists.</li>
 * </ul>
 * Production note: prompts can hold personal data. Disable with {@code lab.trace.enabled=false}.
 */
public class TraceStore {

    static final int MAX_TRACES = 50;
    static final int MAX_SPANS = 500;
    static final int MAX_TEXT = 4000;

    private final Map<String, Trace> traces = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Trace> eldest) { return size() > MAX_TRACES; }
    });

    public Trace begin(String id, String method, String path) {
        Trace t = new Trace(id, method, path);
        traces.put(id, t);
        return t;
    }

    public Trace get(String id) { return traces.get(id); }

    // ---- model --------------------------------------------------------------------------------

    public static final class Trace {
        final String id, method, path;
        final long startNanos = System.nanoTime();
        final AtomicInteger ids = new AtomicInteger();
        final List<Span> spans = new CopyOnWriteArrayList<>();
        final List<PromptDto> prompts = new CopyOnWriteArrayList<>();
        volatile int status;
        volatile long totalMs = -1;

        Trace(String id, String method, String path) { this.id = id; this.method = method; this.path = path; }

        Span startSpan(String name, int parent, int depth) {
            if (spans.size() >= MAX_SPANS) return null;
            Span s = new Span(ids.incrementAndGet(), parent, name, depth, (System.nanoTime() - startNanos) / 1_000_000);
            spans.add(s);
            return s;
        }

        void addPrompt(List<SegmentDto> segments) {
            int total = segments.stream().mapToInt(SegmentDto::tokens).sum();
            prompts.add(new PromptDto(prompts.size() + 1, segments, total));
        }

        public void finish(int status, long totalMs) { this.status = status; this.totalMs = totalMs; }

        TraceDto toDto() {
            List<SpanDto> out = new ArrayList<>();
            for (Span s : spans) out.add(s.toDto());
            return new TraceDto(id, method, path, status, totalMs, totalMs >= 0, out, new ArrayList<>(prompts));
        }
    }

    public static final class Span {
        final int id, parent, depth;
        final String name;
        final long startMs;
        volatile long durationMs = -1;
        volatile String error;
        volatile Map<String, String> attrs = Map.of();

        Span(int id, int parent, String name, int depth, long startMs) {
            this.id = id; this.parent = parent; this.name = name; this.depth = depth; this.startMs = startMs;
        }

        void stop(long durationMs, Map<String, String> attrs) { this.durationMs = durationMs; this.attrs = attrs; }
        void fail(String error) { this.error = error; }
        SpanDto toDto() { return new SpanDto(id, parent, name, depth, startMs, durationMs, error, attrs); }
    }

    // ---- JSON shapes --------------------------------------------------------------------------

    public record SpanDto(int id, int parent, String name, int depth, long startMs, long durationMs, String error, Map<String, String> attrs) {}
    public record SegmentDto(String kind, String label, int chars, int tokens, String text) {}
    public record PromptDto(int round, List<SegmentDto> segments, int totalTokens) {}
    public record TraceDto(String id, String method, String path, int status, long totalMs, boolean finished,
                           List<SpanDto> spans, List<PromptDto> prompts) {}

}
