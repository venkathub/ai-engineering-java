package com.aiengineering.llm_fundamentals.shared;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Sliding-window rate limiter: at most {@code limit} calls per client in any {@code windowMs} milliseconds.
 *
 * <ul>
 *   <li><b>What</b>: remembers the time of each client's recent calls and refuses a call when the window is full.</li>
 *   <li><b>Why</b>: several lab endpoints spend real money on every call. A loop, a bug or a stranger must not be able to run up a bill.</li>
 *   <li><b>When</b>: asked once per guarded request, before the request reaches a controller.</li>
 *   <li><b>Where</b>: plain Java in {@code shared} (no Spring) so it is trivial to unit test and to reuse in other modules.</li>
 *   <li><b>Who</b>: a client is whatever key the caller passes (the API layer passes the remote address).</li>
 *   <li><b>Which</b>: in-memory and per instance. With several instances behind a load balancer each keeps its own count, so use a shared
 *       store (Redis, an API gateway) for a hard global limit. This is a learning-sized guard, not a gateway.</li>
 *   <li><b>How</b>: a deque of timestamps per client; old ones are dropped on each call. Memory is bounded by evicting idle clients.</li>
 * </ul>
 */
public final class RateLimiter {
    private static final int MAX_CLIENTS = 10_000;

    private final int limit;
    private final long windowMs;
    private final LongSupplier clock;
    private final Map<String, Deque<Long>> calls = new ConcurrentHashMap<>();

    public RateLimiter(int limit, long windowMs, LongSupplier clock) {
        if (limit < 1 || windowMs < 1) throw new IllegalArgumentException("limit and window must be positive");
        this.limit = limit;
        this.windowMs = windowMs;
        this.clock = clock;
    }

    public RateLimiter(int limit, long windowMs) {
        this(limit, windowMs, System::currentTimeMillis);
    }

    /** Records the call and returns 0 when allowed, otherwise how many milliseconds the client must wait. */
    public long tryAcquire(String client) {
        long now = clock.getAsLong();
        if (calls.size() > MAX_CLIENTS) evictIdle(now);
        Deque<Long> q = calls.computeIfAbsent(client, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && now - q.peekFirst() >= windowMs) q.pollFirst();
            if (q.size() >= limit) return Math.max(1, windowMs - (now - q.peekFirst()));
            q.addLast(now);
            return 0;
        }
    }

    private void evictIdle(long now) {
        calls.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                Long last = e.getValue().peekLast();
                return last == null || now - last >= windowMs;
            }
        });
    }
}
