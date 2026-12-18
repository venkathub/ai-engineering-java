package com.aiengineering.resilience;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** GET /ask?tenant=acme&q=... - ask twice and watch the second answer return instantly from cache. */
@RestController
public class ResilienceController {
    private final FallbackPolicy policy;
    private final RetryDemo retryDemo;
    private final org.springframework.cache.CacheManager cacheManager;

    public ResilienceController(FallbackPolicy policy, RetryDemo retryDemo, org.springframework.cache.CacheManager cacheManager) {
        this.policy = policy;
        this.retryDemo = retryDemo;
        this.cacheManager = cacheManager;
    }

    /** Free demo: fails {@code failures} times then succeeds. 0-3 failures recover; 4+ exhaust the retries. */
    @GetMapping("/retry-demo")
    public java.util.Map<String, Object> retryDemo(@RequestParam(defaultValue = "2") int failures) {
        retryDemo.reset();
        long t0 = System.nanoTime();
        try {
            String r = retryDemo.flaky(failures, 0);
            return java.util.Map.of("result", r, "attempts", retryDemo.attempts(), "millis", (System.nanoTime() - t0) / 1_000_000);
        } catch (RuntimeException e) {
            return java.util.Map.of("result", "FAILED after retries: " + e.getMessage(), "attempts", retryDemo.attempts(), "millis", (System.nanoTime() - t0) / 1_000_000);
        }
    }

    @PostMapping("/cache/clear")
    public String clear() {
        cacheManager.getCacheNames().forEach(n -> cacheManager.getCache(n).clear());
        return "cache cleared";
    }

    @GetMapping("/ask")
    public String ask(@RequestParam String tenant, @RequestParam String q) {
        return policy.answerWithFallback(tenant, q);
    }
}
