# 15 - Resilience, Caching & Performance

| Question | Answer |
|---|---|
| **What** | Patterns that keep the AI feature fast, cheap and available when providers are slow or failing. |
| **Why** | LLM APIs are slow (seconds), rate-limited (HTTP 429) and occasionally down. |
| **When** | Before production traffic. |
| **Where** | Around every outbound model call. |
| **Who** | Platform/SRE + AI engineers. |
| **Which** | Timeouts, retries with backoff (idempotent calls only), fallback model, bulkhead/concurrency limit, response caching, semantic caching, rate limiting. |
| **How** | Spring Framework 7 has built-in `@Retryable` and `@ConcurrencyLimit`; Spring Cache + Caffeine for caching. |

Files: `ResilientChatService`, `ResponseCacheService`, `FallbackPolicy`.
