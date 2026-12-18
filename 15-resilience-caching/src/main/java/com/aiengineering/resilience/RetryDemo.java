package com.aiengineering.resilience;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * A deliberately flaky operation that costs nothing, to SEE retries work.
 *
 * <ul>
 *   <li><b>What</b>: fails the first {@code failures} attempts, then succeeds.</li>
 *   <li><b>Why</b>: LLM outages are hard to reproduce; this makes retry behaviour observable for free.</li>
 *   <li><b>How</b>: {@code @Retryable} retries up to 3 times with exponential backoff, so 0-3 failures succeed and 4+ fail.</li>
 * </ul>
 */
@Component
public class RetryDemo {
    private static final Logger log = LoggerFactory.getLogger(RetryDemo.class);


    private final AtomicInteger attempts = new AtomicInteger();

    @Retryable(maxRetries = 3, delay = 200, multiplier = 2.0)
    public String flaky(int failures, int run) {
        int a = attempts.incrementAndGet();
        log.debug("flaky operation attempt {} (will fail while attempt <= {})", a, failures);
        if (a <= failures) throw new IllegalStateException("simulated provider error (attempt " + a + ")");
        return "succeeded on attempt " + a;
    }

    public void reset() { attempts.set(0); }
    public int attempts() { return attempts.get(); }
}
