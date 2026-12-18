package com.aiengineering.trace;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * Logs every Micrometer observation as an indented start/stop trace with timings.
 *
 * <ul>
 *   <li><b>What</b>: Spring AI wraps each layer (ChatClient call, chat model call, tool call, embedding call, vector-store search) in an "observation". This handler prints them.</li>
 *   <li><b>Why</b>: shows nesting and where time goes, e.g. chat.client > chat model > provider HTTP, or a tool call inside the loop.</li>
 *   <li><b>When</b>: at DEBUG level of logger {@code trace.observation}.</li>
 *   <li><b>Where</b>: registered as a bean; Spring Boot adds all ObservationHandler beans to the registry.</li>
 *   <li><b>Who</b>: you while learning; in production the same observations feed metrics and distributed tracing.</li>
 *   <li><b>Which</b>: HTTP-server observations are skipped (the request filter already logs them).</li>
 *   <li><b>How</b>: start time is stored in the context; depth = number of parent observations.</li>
 * </ul>
 */
class ObservationLoggingHandler implements ObservationHandler<Observation.Context> {

    private static final Logger log = LoggerFactory.getLogger("trace.observation");
    private static final String START = "traceStartNanos";

    @Override
    public boolean supportsContext(Observation.Context context) {
        return !(context instanceof org.springframework.http.server.observation.ServerRequestObservationContext);
    }

    @Override
    public void onStart(Observation.Context ctx) {
        ctx.put(START, System.nanoTime());
        log.debug("{}> {}", indent(ctx), ctx.getName());
    }

    @Override
    public void onError(Observation.Context ctx) {
        log.debug("{}! {} failed: {}", indent(ctx), ctx.getName(), ctx.getError() == null ? "?" : ctx.getError().toString());
    }

    @Override
    public void onStop(Observation.Context ctx) {
        Long t0 = ctx.get(START);
        long ms = t0 == null ? -1 : (System.nanoTime() - t0) / 1_000_000;
        String kv = StreamSupport.stream(ctx.getAllKeyValues().spliterator(), false)
                .filter(k -> !k.getKey().equals("error") || !"none".equals(k.getValue()))
                .map(k -> k.getKey() + "=" + abbreviate(k.getValue()))
                .collect(Collectors.joining(", "));
        log.debug("{}< {} {} ms  [{}]", indent(ctx), ctx.getName(), ms, kv);
    }

    private static String indent(Observation.ContextView ctx) {
        int depth = 0;
        for (var p = ctx.getParentObservation(); p != null; p = p.getContextView().getParentObservation()) depth++;
        return "  ".repeat(depth);
    }

    private static String abbreviate(String s) { return s.length() > 100 ? s.substring(0, 100) + "..." : s; }
}
