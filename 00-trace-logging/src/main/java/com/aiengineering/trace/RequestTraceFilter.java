package com.aiengineering.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Gives every HTTP request a trace id and logs its entry and exit.
 *
 * <ul>
 *   <li><b>What</b>: puts {@code traceId} into the logging MDC, returns it in the {@code X-Trace-Id} response header, logs "-> request" and "<- status + duration".</li>
 *   <li><b>Why</b>: one id ties together every log line of one request (controller, advisors, tools, provider call).</li>
 *   <li><b>When</b>: every request except actuator and static files.</li>
 *   <li><b>Where</b>: servlet filter, first in the chain.</li>
 *   <li><b>Who</b>: a caller may supply its own {@code X-Trace-Id} (validated), which is how traces continue across services (module 10/11).</li>
 *   <li><b>Which</b>: incoming ids are restricted to a safe pattern to prevent log injection.</li>
 *   <li><b>How</b>: MDC is thread-local; it is cleared in {@code finally} so ids never leak to another request.</li>
 * </ul>
 */
class RequestTraceFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger("trace.http");

    private final TraceStore store;

    RequestTraceFilter(TraceStore store) { this.store = store; }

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
        TraceStore.Trace trace = store.begin(traceId, req.getMethod(), req.getRequestURI());
        String query = req.getQueryString() == null ? "" : "?" + abbreviate(req.getQueryString());
        log.debug("-> {} {}{}", req.getMethod(), req.getRequestURI(), query);
        try {
            chain.doFilter(req, res);
        } catch (Exception e) {
            log.debug("<- exception {}: {}", e.getClass().getSimpleName(), abbreviate(String.valueOf(e.getMessage())));
            throw e;
        } finally {
            long ms = (System.nanoTime() - t0) / 1_000_000;
            trace.finish(res.getStatus(), ms);
            log.debug("<- HTTP {} in {} ms", res.getStatus(), ms);
            MDC.remove("traceId");
        }
    }

    private static String abbreviate(String s) { return s.length() > 200 ? s.substring(0, 200) + "..." : s; }
}
