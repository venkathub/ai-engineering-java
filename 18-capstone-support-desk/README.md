# 18 - Capstone: AI Support Desk

Brings modules together into one enterprise-style service.

| Question | Answer |
|---|---|
| **What** | A customer-support assistant: chat UI + RAG over a knowledge base + order-lookup tool + memory + guardrails + metrics. |
| **Why** | Shows how the isolated topics combine, and where each production concern sits. |
| **When** | After modules 01-15. |
| **Where** | `http://localhost:8098/` (chat page), `POST /api/chat`, `/actuator/prometheus`. |
| **Who** | End customers (callers), support team (knowledge base owners), platform team (operations). |
| **Which** | Claude for chat, OpenAI for embeddings, Postgres+pgvector for vectors AND chat history. |
| **How** | `SupportAssistantService` assembles ChatClient + advisors: guard -> memory -> RAG; tool = `OrderTools`. |

## Run
1. `docker compose -f infra/docker-compose.yml up -d`
2. Export `ANTHROPIC_API_KEY` and `OPENAI_API_KEY`, run `SupportDeskApplication`, open the page.

## Test
`mvn -pl 18-capstone-support-desk test` - the integration test starts a real pgvector container (needs Docker) and uses a fake embedding model, so no API keys are needed.

## Learner TODOs
Per-user conversation authorization, ingestion idempotency, an eval suite using module 13, rate limiting using module 15.
