# 04 - Chat Memory

| Question | Answer |
|---|---|
| **What** | Give a stateless LLM a "memory" of the conversation. |
| **Why** | LLM APIs forget everything between calls; you must resend history. |
| **When** | Any multi-turn chat. Trim/summarize when history nears the context window. |
| **Where** | `ChatMemory` + `MessageChatMemoryAdvisor`; persisted in Postgres (JDBC repository). |
| **Who** | Keyed by `conversationId` (per user/session). Beware cross-user leakage. |
| **Which** | Strategies: sliding window, summarization, token-based trimming. |
| **How** | Advisor injects stored messages into each prompt and saves new ones. |

Needs Postgres: `docker compose -f infra/docker-compose.yml up -d`.
Files: `ConversationController`, `MemoryConfig`, `HistoryTrimmingStrategy`.
