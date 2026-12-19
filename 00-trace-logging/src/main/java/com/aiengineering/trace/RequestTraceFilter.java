package com.aiengineering.trace;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Gives every HTTP request a trace id, logs its entry and exit, and writes one entry per call to the API journal file.
 *
 * <ul>
 *   <li><b>What</b>: puts {@code traceId} into the logging MDC, returns it in the {@code X-Trace-Id} response header, logs "-> request" and "<- status + duration",
 *       and (see {@link ApiJournal}) records the whole call, bodies and steps included, in a separate file.</li>
 *   <li><b>Why</b>: one id ties together every log line of one request (controller, advisors, tools, provider call).</li>
 *   <li><b>When</b>: every request except actuator and static files.</li>
 *   <li><b>Where</b>: servlet filter, first in the chain.</li>
 *   <li><b>Who</b>: a caller may supply its own {@code X-Trace-Id} (validated), which is how traces continue across services (module 10/11).</li>
 *   <li><b>Which</b>: incoming ids are restricted to a safe pattern to prevent log injection.</li>
 *   <li><b>How</b>: MDC is thread-local; it is cleared in {@code finally} so ids never leak to another request.
 *       A streamed reply ends later than the controller method, so for async calls the exit is recorded when the container reports completion.</li>
 * </ul>
 */
class RequestTraceFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger("trace.http");

    private final TraceStore store;
    private final ApiJournal journal;
    private final ApiJournal.Settings settings;

    private final ActiveEngine engine;

    RequestTraceFilter(TraceStore store) { this(store, ApiJournal.Settings.defaults()); }

    RequestTraceFilter(TraceStore store, ApiJournal.Settings settings) { this(store, settings, null); }

    RequestTraceFilter(TraceStore store, ApiJournal.Settings settings, ActiveEngine engine) {
        this.engine = engine;
        this.store = store;
        this.settings = settings;
        this.journal = new ApiJournal(settings);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String p = request.getRequestURI();
        return p.startsWith("/actuator") || p.startsWith("/trace/") || p.startsWith("/labkit/") || p.equals("/") || p.endsWith(".html") || p.endsWith(".ico") || p.endsWith(".js") || p.endsWith(".css");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        String incoming = req.getHeader("X-Trace-Id");
        String traceId = incoming != null && incoming.matches("[A-Za-z0-9_-]{1,64}") ? incoming : UUID.randomUUID().toString().substring(0, 8);
        MDC.put("traceId", traceId);
        res.setHeader("X-Trace-Id", traceId);
        long t0 = System.nanoTime();
        Instant at = Instant.now();
        String selected = engine == null ? null : engine.current();   // read when the call arrives, so it is the engine this call ran with
        TraceStore.Trace trace = store.begin(traceId, req.getMethod(), req.getRequestURI());
        String query = req.getQueryString() == null ? "" : "?" + abbreviate(req.getQueryString());
        log.debug("-> {} {}{}", req.getMethod(), req.getRequestURI(), query);

        boolean capture = journal.enabled();
        ContentCachingRequestWrapper request = capture ? new ContentCachingRequestWrapper(req, settings.maxBodyChars()) : null;
        TeeResponse response = capture ? new TeeResponse(res, settings.maxBodyChars()) : null;
        AtomicBoolean finished = new AtomicBoolean();
        Throwable[] failure = new Throwable[1];
        boolean[] streamed = new boolean[1];
        // Runs exactly once: when the call is really over (for a stream: when the last byte was sent).
        Runnable finish = () -> {
            if (!finished.compareAndSet(false, true)) return;
            long ms = (System.nanoTime() - t0) / 1_000_000;
            int status = failure[0] != null && res.getStatus() < 400 ? 500 : res.getStatus();
            trace.finish(status, ms);
            log.debug("<- HTTP {} in {} ms", status, ms);
            if (capture) {
                journal.write(new ApiJournal.Call(traceId, at, req.getMethod(), req.getRequestURI(), req.getQueryString(), req.getRemoteAddr(),
                                status, ms, streamed[0], failure[0] == null ? null : failure[0].getClass().getSimpleName() + ": " + failure[0].getMessage(),
                                req.getContentType(), request.getContentAsByteArray(), Math.max(req.getContentLengthLong(), request.getContentAsByteArray().length),
                                res.getContentType(), response.captured(), response.totalBytes(), selected),
                        trace.toDto());
            }
        };
        try {
            chain.doFilter(capture ? request : req, capture ? response : res);
        } catch (Exception e) {
            failure[0] = e;
            log.debug("<- exception {}: {}", e.getClass().getSimpleName(), abbreviate(String.valueOf(e.getMessage())));
            throw e;
        } finally {
            if (req.isAsyncStarted()) {
                streamed[0] = true;
                req.getAsyncContext().addListener(new AsyncListener() {
                    @Override public void onComplete(AsyncEvent e) { finish.run(); }
                    @Override public void onTimeout(AsyncEvent e) { failure[0] = new IllegalStateException("async timeout"); }
                    @Override public void onError(AsyncEvent e) { failure[0] = e.getThrowable(); }
                    @Override public void onStartAsync(AsyncEvent e) { e.getAsyncContext().addListener(this); }
                });
            } else {
                finish.run();
            }
            MDC.remove("traceId");
        }
    }

    private static String abbreviate(String s) { return s.length() > 200 ? s.substring(0, 200) + "..." : s; }
}
