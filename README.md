# ai-engineering-java - AI Engineering with Java (no ML training)

A skeleton-first learning platform. Every class is a documented skeleton: read the Javadoc (the **Wh** block:
**What / Why / When / Where / Who / Which / How**), then fill in the `TODO(learner)` parts.

**Stack**: Java 21, Maven, Spring Boot 4.2.1, Spring AI 2.1.1, Claude (Anthropic) + OpenAI, Postgres + pgvector.

## Open in IntelliJ
**File > Open >** select the root `pom.xml` > **Open as Project** (details and troubleshooting: [docs/INTELLIJ.md](docs/INTELLIJ.md)). Wait for the Maven import. Each module has a `*Application` class with a green run arrow.

## Setup (once)
1. Copy `.env.example` values into IntelliJ **Run Configuration > Environment variables** (never commit keys).
2. For modules 04, 06, 07: `docker compose -f infra/docker-compose.yml up -d`.
3. Build check: `mvn -q -DskipTests compile`.

## Play with every module (web pages + Bruno)
Every module serves a **playground page** at its own port (for example module 12: `http://localhost:8092/`). Each card is one
API request: edit the fields, press **Send**, see status, timing and response. Free requests (no tokens) are badged `free`;
the others show what they cost. The top bar links all modules.

```bash
docker compose -f infra/docker-compose.yml up -d     # modules 04, 06, 07, 18
./mvnw -q -DskipTests package
scripts/start-all.sh 01 04 12                         # start only what you need (each JVM ~300MB; all 18 need ~6GB)
scripts/stop-all.sh
```

**Bruno collection**: open the `bruno/` folder in [Bruno](https://www.usebruno.com/) (*Open Collection*), choose the `local` environment, and run a
folder or a single request. Or from the CLI: `cd bruno && npx @usebruno/cli run 12-guardrails-security --env local`.
Requests carry assertions (status, and content where the answer is deterministic). Module 10 must run in order (initialize first: it stores the MCP session id).

**Redesigned lab pages (18, 01, 06):** course map, predict-before-you-send, journey strip, replay, timeline and an x-ray of what the model really received. See the "Lab pages" section of [docs/TRACING.md](docs/TRACING.md).

**Debug trace:** every request prints an end-to-end trace (trace id, each Spring AI layer with timings, full prompt/response, tool calls). See [docs/TRACING.md](docs/TRACING.md).

Pages and Bruno files are generated from one spec: edit `tools/playground_spec.py`, then `python3 tools/gen_playground.py`.

## Learning roadmap (do in order)
| # | Module | AI Engineer skill | Port |
|---|---|---|---|
| 01 | llm-fundamentals | LLM calls, tokens, streaming, options | 8081 |
| 02 | prompt-engineering | Templates, few-shot, versioning | 8082 |
| 03 | structured-output | Typed JSON output, validation | 8083 |
| 04 | chat-memory | Conversation state, trimming | 8084 |
| 05 | embeddings | Vectors, similarity | 8085 |
| 06 | rag-basics | Ingest, retrieve, answer with sources | 8086 |
| 07 | rag-advanced | Chunking, rewrite, rerank, access control | 8087 |
| 08 | tool-calling | Functions the model can call, safety | 8088 |
| 09 | agents | Agent loop, workflows, budgets | 8089 |
| 10 | mcp-server | Publish tools via Model Context Protocol | 8090 |
| 11 | mcp-client | Consume MCP tools | 8091 |
| 12 | guardrails-security | Injection, PII, moderation (OWASP LLM Top 10) | 8092 |
| 13 | evaluation | Golden sets, LLM-as-judge, retrieval metrics | 8093 |
| 14 | observability-cost | Metrics, tokens, cost, budgets | 8094 |
| 15 | resilience-caching | Retry, fallback, caching, limits | 8095 |
| 16 | multimodal | Image input, upload validation | 8096 |
| 17 | multi-provider | Claude / OpenAI / Ollama / Bedrock by profile | 8097 |
| 18 | capstone-support-desk | Everything together + chat UI + Docker/K8s + Testcontainers | 8098 |

## Security notes (read before you deploy or expose anything)

This is a **learning project**. It is safe to run on your own machine; it is not hardened for the open internet.

- **API keys** live only in `.env` (git-ignored) or your IDE run configuration. `.env.example` has placeholders. Never commit a real key; in production use a secret manager.
- **Learning-mode logging** prints full prompts and answers at DEBUG, so personal data can end up in logs. Set `com.aiengineering` and `org.springframework.ai` to INFO for anything real. Never turn on HTTP wire logging of a provider client: it prints the API key.
- **`/trace/{id}`** returns recent prompts and answers. Turn it off with `lab.trace.enabled=false` when the app is reachable by anyone else.
- **Endpoints spend money.** Only module 01 has a rate limit (`lab.security.rate-limit-per-minute`) and an optional access key (`LAB_API_KEY`, header `X-Lab-Key`). The other modules have neither: put real authentication and quotas (Spring Security or an API gateway) in front before sharing them.
- **Database**: `infra/docker-compose.yml` starts Postgres on `127.0.0.1` with the local-development login `ai` / `ai`. Change it, and do not publish the port, on any shared machine.
- **Found a vulnerability?** Please open a private security advisory on the repository instead of a public issue.

## Verified vs. not verified
- Verified live with real keys: every request in the Bruno collection passes against all 18 running modules (17/17 folders plus capstone), and the pages were exercised in a browser for guard check, MCP session, streaming and image upload.
- Verified here (fresh clone, no API keys, 2026-12-18): all 20 modules build and 65 tests pass, including a real pgvector container (Docker). Module 01 alone has 49 tests (architecture rules, HTTP contract, access guard, the Claude adapter against a fake server).
- Verified against the Spring AI 2.1.1 jars: advisor API, MCP property names, chat-memory/pgvector/model property names, `@Retryable`/`@ConcurrencyLimit`/`@EnableResilientMethods`.
- NOT verified (needs your keys/accounts): live calls to Claude/OpenAI/Ollama/Bedrock, MCP client-to-server round trip, vision, Kubernetes manifest, Docker image build.
- Model ids (`claude-sonnet-5-5`, `gpt-4o-mini`, Bedrock id) are examples: confirm them in the provider docs. Module 01's cost estimator uses list prices read from the providers' official pages on 2026-12-18 (they change, and exclude discounts); pricing elsewhere is left empty on purpose.
- Excluded on purpose: model training/fine-tuning (ML).

## License

MIT, see [LICENSE](LICENSE). Copyright (c) 2026 Venkatesh S.
