package com.aiengineering.trace;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves one request's trace as JSON: {@code GET /trace/{traceId}}.
 *
 * <ul>
 *   <li><b>What</b>: spans (timed steps) and prompt snapshots for a trace id.</li>
 *   <li><b>Why</b>: powers the journey strip, timeline, replay and x-ray in the lab pages.</li>
 *   <li><b>When</b>: right after a request; the id comes from the {@code X-Trace-Id} response header.</li>
 *   <li><b>Where</b>: every module that includes the 00-trace-logging library.</li>
 *   <li><b>Who</b>: LEARNING ONLY. It exposes prompts with no login. Turn off with {@code lab.trace.enabled=false} outside your laptop.</li>
 *   <li><b>Which</b>: only the latest 50 requests are kept; older ids return 404.</li>
 *   <li><b>How</b>: the id is validated against a strict pattern before lookup.</li>
 * </ul>
 */
@RestController
class TraceController {

    private final TraceStore store;

    TraceController(TraceStore store) { this.store = store; }

    @GetMapping("/trace/{id}")
    ResponseEntity<TraceStore.TraceDto> get(@PathVariable String id) {
        if (!id.matches("[A-Za-z0-9_-]{1,64}")) return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        TraceStore.Trace t = store.get(id);
        return t == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(t.toDto());
    }
}
