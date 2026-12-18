# 14 - Observability & Cost Control

| Question | Answer |
|---|---|
| **What** | See what your AI feature does in production: latency, errors, token usage, cost, prompts/answers (redacted). |
| **Why** | You can't fix or budget what you can't see; LLM bills grow silently. |
| **When** | From the first deployment. |
| **Where** | Micrometer metrics -> Prometheus/Grafana; traces -> OpenTelemetry; logs -> central store. |
| **Who** | Platform/SRE run the stack; AI engineers define AI-specific metrics; finance reads cost dashboards. |
| **Which** | Tag metrics by model, feature, tenant and prompt version. Never log raw PII. |
| **How** | Spring AI emits Micrometer observations; add custom counters for tokens and USD. |

Metrics endpoint: `http://localhost:8094/actuator/prometheus`.
Files: `TokenUsageRecorder`, `CostCalculator`, `BudgetGuard`.
