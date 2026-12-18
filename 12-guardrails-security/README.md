# 12 - Guardrails & AI Security

| Question | Answer |
|---|---|
| **What** | Controls that keep AI input/output safe, compliant and on-topic. |
| **Why** | LLM apps have new attack surface: prompt injection, data leakage, jailbreaks, toxic output, over-privileged tools. |
| **When** | Before every production release; re-test continuously. |
| **Where** | Input guard (before the model), output guard (after), tool guard (before actions). |
| **Who** | Security, legal/compliance and AI engineers together. Map to OWASP Top 10 for LLM Applications. |
| **Which** | PII redaction, injection detection, topic allow-list, output moderation, size limits, audit logging. |
| **How** | Implement as Spring AI advisors / servlet filters so they apply uniformly. |

Files: `InputGuardAdvisor`, `PiiRedactor`, `OutputModerator`.
