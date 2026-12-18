package com.aiengineering.observability;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Records token usage as metrics.
 *
 * <ul>
 *   <li><b>What</b>: counters for input/output tokens per model and feature.</li>
 *   <li><b>Why</b>: tokens are the unit of billing and of latency.</li>
 *   <li><b>When</b>: after every LLM response (read usage from ChatResponse metadata).</li>
 *   <li><b>Where</b>: Micrometer registry -> /actuator/prometheus.</li>
 *   <li><b>Who</b>: dashboards for SRE + finance.</li>
 *   <li><b>Which</b>: keep tag cardinality low (never user ids as tags!).</li>
 *   <li><b>How</b>: {@code registry.counter(name, tags).increment(n)}.</li>
 * </ul>
 */
@Component
public class TokenUsageRecorder {
    private static final Logger log = LoggerFactory.getLogger(TokenUsageRecorder.class);


    private final MeterRegistry registry;

    public TokenUsageRecorder(MeterRegistry registry) {
        this.registry = registry;
    }

    public void record(String model, String feature, long inputTokens, long outputTokens) {
        log.debug("recording metrics ai.tokens.input/output model={} feature={}", model, feature);
        registry.counter("ai.tokens.input", "model", model, "feature", feature).increment(inputTokens);
        registry.counter("ai.tokens.output", "model", model, "feature", feature).increment(outputTokens);
    }
}
