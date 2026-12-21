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
| 07 | rag-advanced | Chunking strategies, rewrite, hybrid search, rerank, tenant filter | 8087 |
| 08 | tool-calling | Tool definitions, the tool loop, argument checks, policy, approval by a person, audit | 8088 |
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

## Three engines: Spring AI, plain Java, official SDK (modules 01 to 03)
Each of these modules can talk to the model in three ways, behind the same ports. All three exist in every running app, and **you can switch between them at runtime, with no restart**: use the engine dropdown in the page header, or `POST /engine` (`/lab/engine` in 01) with `{"engine":"springai|plain|sdk"}`. The start value is `app.llm.engine` in `application.yml`, or the env var `LLM_ENGINE`. A switch is global to the running app and is not saved.

| | `springai` (default) | `plain` | `sdk` |
|---|---|---|---|
| Claude call | Spring AI `ChatClient` | `00-plain-llm`: the JDK `HttpClient` posting to `/v1/messages` | `00-sdk-llm`: the official Anthropic Java SDK (`anthropic-java-core`) |
| OpenAI call (module 01, streamed too) | Spring AI `OpenAiChatModel` | `OpenAiChatCompletions`: the JDK `HttpClient` posting to `/v1/chat/completions` | the official OpenAI Java SDK (`openai-java-core`) |
| HTTP, retries, JSON | the framework | you write them (retry loop, SSE reader, JSON) | the SDK: typed request/response classes, built-in retries, streaming events |
| Prompt templates (02) | Spring AI `PromptTemplate` | `Templates.render`, 25 lines | reuses the plain renderer (the SDK has no templates) |
| Structured output (03) | `responseEntity()` + `BeanOutputConverter` | `RecordSchema` + `RecordJson` | reuses the plain schema and parser |
| Prompt caching (`/cached`, 02) | `AnthropicChatOptions.cacheOptions(SYSTEM_ONLY)` | top-level `cache_control` in the request body | `cacheControl(...)` on the request params |
| Streamed structured output (03) | `outputSchema` + `stream()` | `output_config.format` + SSE reader | `OutputConfig` + streaming events |
| Second provider for 02 and 03 (`/provider`, badge in the page) | `OpenAiChatOptions.outputSchema(...)` | `response_format: json_schema` + `OpenAiChatCompletions.chat` | `ResponseFormatJsonSchema` on `ChatCompletionCreateParams` |
| Provider-native output (`mode: native`, 02 and 03) | `AnthropicChatOptions.outputSchema(...)` | `output_config.format` in the request body | `OutputConfig` / `JsonOutputFormat` on the request params |
| Classpath | Spring AI | no Spring, no Spring AI | no Spring, no Spring AI |

How it is wired: **every model call lives in one module, `00-llm-engines`.** It owns the `LlmChat`, `LlmToolChat` (tool calls, used by module 08) and `OpenAiChat` contracts, the three engines, the engine switch (`/engine` and `/lab/engine`), the keys, URLs, timeouts and retries, the raw Claude client (models, token counting, sampling), and the retired-model fallback. It is a Spring Boot auto-configuration: add the dependency and the beans exist. Each contract has one `@Primary` router (built on `00-plain-llm`'s `EngineRouter`, a JDK dynamic proxy) that forwards every call to the engine selected at that moment. Modules 01 to 03 keep only their own topic.

Packages of `00-llm-engines` (`com.aiengineering.llm`), each with a `package-info.java`: `chat` (provider-neutral chat contracts: `LlmChat`, `OpenAiChat`, request, answer, stream chunk), `capability` (provider-neutral ports for what a provider offers beyond chat: model list, token counting, sampling), `springai`, `plain` and `sdk` (the three engines), `anthropic` (Claude-only code: the raw client that implements the `capability` ports), `fallback` (retired-model decorators), `config` (wiring) and `api` (engine endpoints).

| If you need to... | Open only |
|---|---|
| fix a Claude call, change a timeout, retry or key setting | `00-llm-engines/.../config/AnthropicEngineConfig.java` (and the engine class it names) |
| fix an OpenAI call | `00-llm-engines/.../config/OpenAiEngineConfig.java` |
| fix one engine (say Spring AI streaming) | that engine's package in `00-llm-engines` (`springai`, `plain` or `sdk`) |
| add an OpenAI-compatible provider | one block under `lab.gateways` (01's `application.yml`; for 02 and 03 the defaults are in `00-llm-engines`, switched on by `lab.provider-switch.gateways`); `OpenAiGateway` builds its three engines |
| change HTTP internals, SSE reading, retries | `00-plain-llm` or `00-sdk-llm` |
| change the retired-model rules | `00-plain-llm/.../model` |

Three more things that used to be copied into each lesson module are now shared the same way: the **engine dropdown script** (`/llmkit/engine-picker.js`, served by `00-llm-engines`; a page adds one `<script>` line), the **Claude and engine settings** (`llm-engines-defaults.properties`: key, model, token cap, timeouts, start engine and retired-model mode; a module's `application.yml`, env vars and `.env` still win, so a module sets a value only when it differs), and the **Bruno engine requests** (`bruno/00-llm-engines`, with an `enginePort` variable for 8081, 8082 or 8083).

Architecture tests enforce it. In 01, 02 and 03, `ArchitectureTest.modelCallsLiveOnlyInTheSharedLlmModule` fails the build if their code imports an HTTP client, an SDK or a Spring AI chat class. In `00-llm-engines`, `ArchitectureTest` keeps the contracts free of any engine and the three engines independent siblings, and `LlmEnginesWiringTest` boots the auto-configuration. What stays in each topic module is what that module teaches: 02's template renderers, 03's schema and JSON parsing (which call the model only through `LlmChat`), 01's provider comparison and token, model and sampling screens.

**See it in the API journal.** Every entry in modules 01 to 03 has an `engine   :` line with the engine selected when the call arrived (also for token counting, model lists and the engine endpoint itself; those use the app's direct HTTP client whatever is selected, and the engine endpoint's own entry shows the engine from before the switch). Each model step names the engine that really served it, and the flow shows the adapter class that ran:

```
time     : total 3.1 s   |   api wait 2.4 s (77%)   |   library work 0 ms (0%)   |   your code 45 ms (1%)   |   cold start 658 ms (21%, first call to api.anthropic.com)   |   1 model call, 1 http call, 8 methods
flow     : start     took     layer                                     call
           +20 ms    3.1 s    [structured-output/api]                   ExtractionController.extract(ExtractRequest)
           +20 ms    3.1 s    [structured-output/application]             InvoiceService.extract(String,boolean)
           +21 ms    3.1 s    [structured-output/application]               ValidatingExtractor.run(String,boolean,Function,Function)
           +23 ms    3.1 s    [plain-llm/engine]                              EngineRouter.StructuredLlm.one(String,String,Class) -> sdk
           +24 ms    3.1 s    [structured-output/infrastructure.plain]          SchemaPromptStructuredLlm.one(String,String,Class)
           +25 ms    3.0 s    [llm-engines/fallback]                              ModelFallbackLlmChat.complete(ChatRequest)
           +25 ms    3.0 s    [plain-llm/engine]                                    EngineRouter.LlmChat.complete(ChatRequest) -> sdk
           +25 ms    3.0 s    [llm-engines/sdk]                                       SdkLlmChat.complete(ChatRequest)
           +27 ms    3.0 s    [model/anthropic]                                         Claude claude-sonnet-5-5   via Anthropic SDK   300 in / 53 out tokens   end_turn
           +536 ms   2.4 s    [http]                                                      via api.anthropic.com   HTTP 200
                                                                                          phases   prepare 509 ms  |  api wait 2.4 s  |  finish 149 ms   (first call to api.anthropic.com since the app started: includes one-time Java warm-up)
```

Each engine labels its own spans (`plain` and `sdk` in their clients, Spring AI's through a filter in `00-trace-logging`), so a call that bypasses the switch is never mislabelled.

Verified live with the real model on each of the three engines: all three Bruno collections pass, with one honest exception on `plain` and `sdk` (see module 01, "Spring AI vs plain Java"). The same prompt gave identical token counts on all three engines in the journal. What you give up without Spring AI: advisors, observation conventions and other providers; the prompt x-ray ("What the model received") still works: `plain` and `sdk` hand their prompt to the trace through the model observation (system / memory / your message; they send no tools or retrieved context), including streamed calls. The x-ray of module 01's Send gave the same layers on all three engines.

**About the SDK engine's transport.** Both SDKs (`anthropic-java-core`, `openai-java-core`) split their typed API from the HTTP layer (a separate OkHttp artifact). That artifact was not in the offline Maven cache, so `00-sdk-llm` supplies the HTTP layer itself on the JDK `HttpClient` (`JdkSdkTransport`, `JdkOpenAiTransport`, about 60 lines each). Request building, response parsing, retries and streaming are the real SDKs. Their JSON-schema generators are excluded from the build because they clash with the version Spring AI needs; this lab never calls them. In the API journal the SDK label follows the provider: `via Anthropic SDK` or `via OpenAI SDK`.

**Shared guards.** The access key, rate limit, error mapping and secret redaction live once, in `00-lab-guards` (auto-configured, driven by `lab.security.*` in each module's `application.yml`: `guarded-paths` for module 01, `open-get-paths` for 02 and 03). Every later module gets the same guards by adding that one dependency.

## Adding an LLM provider, and retired models

**A provider that speaks the OpenAI chat format** (Groq, Together, OpenRouter, DeepSeek, a local Ollama...) needs only configuration: copy a block under `lab.gateways` in module 01's `application.yml` (`api-key`, `base-url`, `model`, optional `display-name` and `fallbacks`). It appears as a provider when its key is set, and works on all three engines. Add one line to `00-provider-catalog` (`ProviderCatalog.BUILT_IN`) if you also want its name in the API journal and its key format scrubbed from logs. A provider with its own API (Gemini, Bedrock...) needs one adapter per engine you want; the domain port stays the same.

**If a model is retired** the provider answers "model not found". For Claude, OpenAI, OpenCode, AICredits and any gateway, module 01 then reads that provider's own model list and picks the newest model of the same kind (`gpt-4o-mini` becomes the newest `...-mini`; `claude-3-5-sonnet-...` the newest `claude-sonnet-...`; `deepseek-v3-flash` the newest `deepseek-...-flash`; a dated snapshot becomes the plain alias; `claude-3-5-sonnet-latest` is treated like `claude-3-5-sonnet`). If the provider has no model of that kind left (`gpt-4-turbo` has no `turbo` any more), the newest plain model of the family is used (`gpt-5.5`) and the notice says it is a different kind, so behaviour and price may differ; a family with no plain model (`claude-sonnet-...`) is left alone, with the original error. When the provider also offers newer tiered models of that family (`gpt-6.2-sol`, `gpt-6.3-astra`), the notice names them but none is picked: which tier replaces which is the vendor's decision, so set the model or `LAB_MODELS_FALLBACK_OPENAI` to choose. A replacement that is itself retired later is replaced again the same way. A stream that fails after it already sent text is not restarted (the reader would hear the first words twice); the error is passed on, but the model is replaced so the next request works. Three engines, blocking and streaming, share the one replacement. Verified live with real keys on all four providers.

It is a naming heuristic, not the vendor's recommendation (price and behaviour can differ), so you stay in control (`lab.models.*` in `application.yml`, env names in `.env.example`):

| Setting | What it does |
|---|---|
| `mode: auto` (default) | switch and retry once; the swap is shown in a WARN log line, a note on the provider card and `GET /lab/models/status` |
| `mode: suggest` | only propose: the provider's error is shown, you apply the proposal with `POST /lab/models/use?provider=openai&model=...` |
| `mode: off` | never touch the model |
| `fallbacks.<provider>` | models to try first (only if the provider offers them), so your choice beats the heuristic |
| `state-file` | a replacement is remembered across restarts (per provider and configured model; a changed configuration wins). `POST /lab/models/reset` forgets it |

It never runs on success, and never on a bad key, rate limit, parameter error or outage. Only module 01 has it so far; modules 02 and 03 use Claude with the configured model.

## API journal: a short story of every API call

Every module writes a second log file, separate from the console: **`logs/api-journal-<module name>.log`** (relative to the folder you start the app from, git-ignored; one file per day, the lines carry the time). Each API call is a few lines in plain English, including **which of your classes and methods ran**:

```
18:55:02  >> POST /ask   200 OK   4.2 s   trace fa346917
   time     : total 4.2 s   |   api wait 3.1 s (75%)   |   library work 74 ms (2%)   |   your code 316 ms (8%)   |   cold start 658 ms (16%, first call to api.anthropic.com)   |   2 model calls, 2 http calls, 4 methods
   asked    : {"q":"What is the status of order ORD-1001?"}
   flow     : start     took     layer              call
              +37 ms    4.1 s    [tool-calling]     ToolController.ask(AskRequest)
              +37 ms    4.1 s    [tool-calling]       ToolChatService.ask(String)
              +213 ms   2.4 s    [model/anthropic]      Claude claude-sonnet-5-5   via Spring AI   583 in / 58 out tokens   tool_use
              +714 ms   1.7 s    [http]                   via api.anthropic.com   HTTP 200
                                                          phases   prepare 501 ms  |  api wait 1.7 s  |  finish 157 ms   (first call to api.anthropic.com since the app started: includes one-time Java warm-up)
              +2.7 s    6 ms     [tool]                 Tool getOrderStatus
              +2.7 s    0 ms     [tool-calling]         OrderTools.getOrderStatus(String)
              +2.7 s    0 ms     [tool-calling]           ToolSafetyPolicy.evaluate(String)
              +2.7 s    1.5 s    [model/anthropic]      Claude claude-sonnet-5-5   via Spring AI   654 in / 27 out tokens   end_turn
              +2.8 s    1.4 s    [http]                   via api.anthropic.com   HTTP 200
                                                          phases   prepare 53 ms  |  api wait 1.4 s  |  finish 15 ms
   answered : {"answer":"Order ORD-1001 has shipped. Do you need anything else for this order?"}
```

The model line also says **which engine served the call** and the provider, e.g. `Claude claude-sonnet-5-5   via plain Java   1.9 s   ...`, `OpenAI gpt-4o-mini   via OpenAI SDK   ...`, `OpenCode deepseek-v4.1-flash   via Spring AI   ...` (labels: `Spring AI`, `plain Java`, `Anthropic SDK`, `OpenAI SDK`; the SDK label follows the provider). Providers: Claude, OpenAI, OpenCode, AICredits. Finish reasons are written in lower case (`stop`, `end_turn`, `tool_use`). Caveat: Spring AI names every OpenAI-shaped call `openai`, so on the `springai` engine an OpenCode or AICredits call reads `OpenAI`; plain and SDK name the gateway. Keys of the form `oc_sk_...` and `sk-live-...` are hidden like the others.

Each entry starts with a `time` line that says where the total went: `api wait` (HTTP calls to the provider), `library work` (inside a model, tool or search step but not waiting: the Spring AI or SDK code building the request and reading the reply), `your code` (outside any step: your own methods) and, on the first call to a provider since the app started, `cold start` (the one-time warm-up inside that call: class loading, lazy client set-up). Each has its share of the total, and the line ends with how many model calls, HTTP calls and traced methods ran. The parts add up to the total: overlapping steps are merged, and cold start is taken out of library work.

The `flow` is a left-aligned table with four columns:

| Column | Meaning |
|---|---|
| `start` | when the call began, as an offset from the start of the request |
| `took` | how long it ran (a parent includes its children) |
| `layer` | `[module/package]` of the class, e.g. `[llm-fundamentals/api]`, `[llm-fundamentals/infrastructure.openai]`, `[llm-engines/fallback]`, `[plain-llm/engine]`; a class in a module's root package gets just `[module]` (`[tool-calling]`); a class from another code base (added through `lab.journal.code-packages`) shows its own package, e.g. `[com.acme.billing]`. Steps show `[model/openai]`, `[http]`, `[tool]`, `[search]` |
| `call` | `Class.method(parameter types)`, indented by who-called-whom |

The layer column is as wide as the longest tag, so the `call` column always lines up. A flow reads top to bottom as: lesson code, then the shared modules that talk to a model (`llm-engines/fallback`, `plain-llm/engine`, `llm-engines/springai`), then the model step and its HTTP call. `EngineRouter.LlmChat.complete(...) -> springai` shows which engine the router picked for that call.

**One-page cheat sheet to print or keep open: [docs/api-journal-cheatsheet.html](docs/api-journal-cheatsheet.html).**

How to read it: the header gives the status and the total time. **time** says where that time went (see above). **engine** is the engine selected when the call arrived. **asked** is what the caller sent. **flow** is the path through your code: your methods with the model, embedding, vector-search, tool and HTTP steps they caused, indented by who called whom. **answered** (or **failed**) is what came back; a stream is joined back into the sentence. `trace` is the `X-Trace-Id` response header, so you can match a call to the console lines. When something fails, `FAILED:` appears on every method the exception passed through, then the exception handler.

- **Find a call**: `grep -A12 'trace 433a6fed' logs/api-journal-*.log`. Entries start with `>>` at the beginning of the line; anything a caller typed is escaped onto one line, so it can never fake an entry.
- **A streamed reply** (`/chat/stream`) is written when the stream really ends, marked `(streamed)`, with the real total time. Methods that return a stream are timed only until they return; the model step that follows is listed at the top level.
- **Safe by default**: keys, tokens and passwords are replaced by `[REDACTED]`; text is cut (300 characters in this style); request headers are never logged; method arguments and return values are never recorded (class, method name, parameter TYPES and timings only).
- **Where the time went**: each model step has a `phases` line: `prepare` (Java before the request leaves) | `api wait` (the HTTP call) | `finish` (Java after the reply; `streaming` for a stream). The first call to each provider is marked, because one-time Java warm-up lands in it (measured: about 0.5 s on the first call, 1 to 6 ms after). The inside of `api wait` (DNS, connect, TLS, waiting for the model) needs the profiler recipe in `docs/TRACING.md`.
- **Nothing is hidden**: every traced method call is listed, including instant getters (`id()`, `model()`), so the flow is complete. `lab.journal.style: detailed` adds every attribute of every step, full class names, bodies up to `max-body-chars`.
- **Switches** (in a module's `application.yml`): `lab.journal.enabled` (default `true`), `lab.journal.style` (`simple` default, or `detailed`), `lab.journal.trace-code` (`true`; `false` removes the class and method tracking), `lab.journal.code-packages` (`com.aiengineering`, comma separated), `lab.journal.max-body-chars` (4000), `lab.journal.include-prompt-text` (`false`, detailed style only), `lab.journal.file` (path). The file rolls at 10 MB, keeps 14 days, at most 200 MB.
- **How the class and method tracking works**: at start-up your own beans (controllers, services, adapters) are wrapped in a thin proxy that notes each call. Engine routers (JDK proxies, not beans) report themselves, so the flow shows `EngineRouter.OpenAiChat.call(...) -> springai`; code that Spring cannot wrap can call `CallRecorder.record(type, method, returnType, body)` by hand. Limits: a method calling another method of the SAME object (`this.x()`) is not seen (wrap that step in `CallRecorder.record` if it matters); final classes, records, configuration classes and filters are not wrapped; at most 300 calls are kept per request; calls made on threads that do not carry the trace id (some reactive code) are not attributed.
- **Other limits**: texts can still contain personal data typed by a caller, so keep the file private and set a retention that fits your rules. Only calls that pass the trace filter are recorded (not `/actuator`, `/trace/*`, `/labkit/*` or static pages). Because the library supplies `logback-spring.xml`, Spring Boot's `logging.file.*` settings are not used; use `lab.journal.file` for the journal. The journal file is created when an app starts, so test runs of modules can leave empty or small `logs/` files (git-ignored).

## Security notes (read before you deploy or expose anything)

This is a **learning project**. It is safe to run on your own machine; it is not hardened for the open internet.

- **API keys** live only in `.env` (git-ignored) or your IDE run configuration. `.env.example` has placeholders. Never commit a real key; in production use a secret manager.
- **Learning-mode logging** prints full prompts and answers at DEBUG, so personal data can end up in logs. Set `com.aiengineering` and `org.springframework.ai` to INFO for anything real. Never turn on HTTP wire logging of a provider client: it prints the API key.
- **`/trace/{id}`** returns recent prompts and answers. Turn it off with `lab.trace.enabled=false` when the app is reachable by anyone else.
- **Endpoints spend money.** The modules built on the shared library `00-lab-guards` (01 to 06 so far) have a rate limit (`lab.security.rate-limit-per-minute`) and an optional access key (`LAB_API_KEY`, header `X-Lab-Key`). The key is off by default, and both are a safety net, not an identity system. The other modules have neither. For any of them, put real authentication and quotas (Spring Security or an API gateway) in front before sharing them.
- **Database**: `infra/docker-compose.yml` starts Postgres on `127.0.0.1` with the local-development login `ai` / `ai`. Change it, and do not publish the port, on any shared machine.
- **Found a vulnerability?** Please open a private security advisory on the repository instead of a public issue.

## Verified vs. not verified
- Verified live with real keys: every request in the Bruno collection passes against all 18 running modules (17/17 folders plus capstone), and the pages were exercised in a browser for guard check, MCP session, streaming and image upload.
- Verified here (2026-12-19): all 25 modules build and 337 tests pass in the working tree, including a real pgvector container (Docker). Modules 01, 02 and 03 are at the full standard (layered structure, guards, architecture and HTTP contract tests, a lab page, a Bruno collection with asserts): 57, 50 and 51 tests (the shared guards are tested once in `00-lab-guards`, the shared model-call code once in `00-llm-engines`, 25 tests). Module 04 (chat memory) reached the same standard on 2026-12-20 with 144 tests of its own (the 337 above was counted before that). Module 05 (embeddings) reached it on 2026-12-20 too, with 93 tests of its own and a live check against OpenAI embeddings (143 of 143 assertions). Module 06 (RAG basics) reached it on 2026-12-20 as well, with 101 tests of its own (one set runs against a real pgvector container; 88 before an independent review added 13) and a live check on pgvector with OpenAI embeddings and Claude (155 of 155 assertions). Module 07 (advanced RAG) reached it on 2026-12-20 too, with 132 tests of its own (two sets run against a real pgvector container) and a live check on pgvector with OpenAI embeddings and Claude (236 of 236 assertions). Module 08 (tool calling) reached it on 2026-12-21, with 103 tests of its own (90 before an independent review added 13), 7 new tests for tool calls in `00-llm-engines`, and a live check with Claude on all three engines (272 of 272 assertions each). Modules 09 to 18 are still skeletons.
- Verified against the Spring AI 2.1.1 jars: advisor API, MCP property names, chat-memory/pgvector/model property names, `@Retryable`/`@ConcurrencyLimit`/`@EnableResilientMethods`.
- NOT verified (needs your keys/accounts): live calls to Claude/OpenAI/Ollama/Bedrock, MCP client-to-server round trip, vision, Kubernetes manifest, Docker image build.
- Model ids (`claude-sonnet-5-5`, `gpt-4o-mini`, Bedrock id) are examples: confirm them in the provider docs. Module 01's cost estimator uses list prices read from the providers' official pages on 2026-12-18 (they change, and exclude discounts); pricing elsewhere is left empty on purpose.
- Excluded on purpose: model training/fine-tuning (ML).

## License

MIT, see [LICENSE](LICENSE). Copyright (c) 2026 Venkatesh S.
