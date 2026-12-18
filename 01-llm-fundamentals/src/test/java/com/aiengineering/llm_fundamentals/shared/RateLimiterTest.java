package com.aiengineering.llm_fundamentals.shared;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A fake clock makes time-based rules exact and instant to test. */
class RateLimiterTest {
    private final AtomicLong now = new AtomicLong(1_000);

    @Test
    void allowsUpToTheLimitThenRefusesWithTheWaitTime() {
        var limiter = new RateLimiter(3, 60_000, now::get);
        for (int i = 0; i < 3; i++) assertEquals(0, limiter.tryAcquire("a"));
        now.addAndGet(10_000);
        long wait = limiter.tryAcquire("a");
        assertEquals(50_000, wait, "the oldest call leaves the window 60 s after it was made");
    }

    @Test
    void theWindowSlidesSoCallsAreAllowedAgain() {
        var limiter = new RateLimiter(2, 1_000, now::get);
        assertEquals(0, limiter.tryAcquire("a"));
        assertEquals(0, limiter.tryAcquire("a"));
        assertTrue(limiter.tryAcquire("a") > 0);
        now.addAndGet(1_000);
        assertEquals(0, limiter.tryAcquire("a"));
    }

    @Test
    void clientsAreCountedSeparately() {
        var limiter = new RateLimiter(1, 60_000, now::get);
        assertEquals(0, limiter.tryAcquire("a"));
        assertEquals(0, limiter.tryAcquire("b"));
        assertTrue(limiter.tryAcquire("a") > 0);
    }

    @Test
    void rejectsNonsenseSettings() {
        assertThrows(IllegalArgumentException.class, () -> new RateLimiter(0, 1000));
        assertThrows(IllegalArgumentException.class, () -> new RateLimiter(1, 0));
    }
}
