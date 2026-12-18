package com.aiengineering.resilience;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * What to do when the primary model fails.
 *
 * <ul>
 *   <li><b>What</b>: ordered degradation - cached answer -> live call -> friendly static message.</li>
 *   <li><b>Why</b>: graceful degradation beats an error page.</li>
 *   <li><b>When</b>: after retries are exhausted.</li>
 *   <li><b>Where</b>: wraps {@link ResponseCacheService}.</li>
 *   <li><b>Who</b>: product decides acceptable degraded behaviour.</li>
 *   <li><b>Which</b>: a secondary provider (module 17 shows Claude/OpenAI/Ollama/Bedrock switching) is the best fallback.</li>
 *   <li><b>How</b>: try/catch chain; learner TODO = emit a metric per level so silent degradation is visible.</li>
 * </ul>
 */
@Component
public class FallbackPolicy {
    private static final Logger log = LoggerFactory.getLogger(FallbackPolicy.class);


    private final ResponseCacheService cache;

    public FallbackPolicy(ResponseCacheService cache) {
        this.cache = cache;
    }

    public String answerWithFallback(String tenantId, String question) {
        try {
            return cache.cachedAnswer(tenantId, question);
        } catch (RuntimeException ex) {
            log.debug("fallback engaged after retries failed: {} - returning a friendly static message", ex.toString());
            return "The assistant is temporarily unavailable. Please try again shortly.";
        }
    }
}
