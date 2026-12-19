# 01 - LLM Fundamentals

| Question | Answer |
|---|---|
| **What** | Talk to a Large Language Model (LLM) from Java: send a prompt, get text back, stream it, tune it. |
| **Why** | Every AI feature (chatbot, RAG, agent) is built on this one call. Master it first. |
| **When** | Day 1. Do this before any other module. |
| **Where** | `ChatClient` (Spring AI) -> provider API (Anthropic Claude / OpenAI) over HTTPS. |
| **Who** | You (client code), the provider (hosts the model), your org (pays per token). |
| **Which** | Provider is chosen by `spring.ai.model.chat` in `application.yml`. |
| **How** | `ChatClient.prompt().user("...").call().content()`. |

## Concepts to learn here
tokens, context window, temperature/top-p, max-tokens, system vs user vs assistant roles, streaming (SSE), provider differences, cost per token.

## Code structure (layered, ports and adapters)
```
com.aiengineering.llm_fundamentals
  LlmFundamentalsApplication      entry point (component scan covers every layer below)
  api/              HTTP edge. Controllers translate requests <-> service calls; ApiExceptionHandler maps errors to 400/502.
  application/      One service per use case. Orchestrates ports, validates input. No HTTP, no provider SDK.
  domain/
    model/          Plain records: ChatRequest, ChatOutcome, StreamChunk, Completion, ...
    port/           Interfaces the domain NEEDS: LlmChat, ChatProvider, ModelCatalog, TokenCounter, SamplingGateway.
    rule/           Validation and limits (Inputs, ConversationPolicy). Pure Java.
  infrastructure/   Adapters that implement the ports.
    springai/       SpringAiLlmChat: the Spring AI ChatClient (the only class that builds ChatClient requests).
    anthropic/      AnthropicHttpClient (models, free token counts, sampling) + AnthropicChatProvider.
    openai/         OpenAiChatProvider (second provider for the comparison).
  shared/           Redact: strips API-key-like text from errors.
```
Dependency rule: `api -> application -> domain <- infrastructure`. `domain` imports no Spring; `application` imports no Spring AI and no HTTP types; `infrastructure` never imports `api`/`application`. `ArchitectureTest` fails the build if someone breaks it, so loose coupling is enforced, not just intended.

| Want to... | Touch only |
|---|---|
| Add a third LLM provider to the comparison | one new `ChatProvider` class in `infrastructure/` (it is picked up automatically) |
| Switch the chat model's provider | `spring.ai.model.chat` in `application.yml` |
| Add a new lab endpoint | a service in `application/`, a method in a controller in `api/` |
| Change a limit (message count, sizes) | `domain/rule/` |
| Test a use case without a provider | `ServicesWithFakePortsTest` shows how (fake ports, no Spring, no key) |

## Production guards (what is in, what is not)

| Concern | What the module does | Where |
|---|---|---|
| Rate limit | 120 guarded requests per minute per client address (`lab.security.rate-limit-per-minute`, 0 = off). Over the limit: HTTP 429 plus `Retry-After`. A refused request never reaches a model. | `api/LabAccessFilter`, `shared/RateLimiter` |
| Access key | Off by default (localhost). Set `LAB_API_KEY` and `/chat` and `/lab/**` need the header `X-Lab-Key`; otherwise 401. The page sends the key saved with `localStorage.labKey = '...'`. Constant-time comparison; the key is never logged or echoed. | `api/LabAccessFilter` |
| Timeouts | Direct Claude calls: 5 s connect, 60 s read. Spring AI Claude calls: `spring.ai.anthropic.timeout` 60 s. OpenAI: 60 s. | `application.yml` (`lab.http.*`) |
| Retries | Up to 3 tries on 408/429/5xx/529 and network errors, with doubling pauses (a `Retry-After` header wins, max 5 s). A 4xx such as "temperature is deprecated" is an answer and is never retried. Spring AI's Claude client retries twice by itself. | `AnthropicHttpClient` |
| Tracing | Direct Claude calls are Micrometer observations named like Spring AI's, so the page's journey, timeline and token counters include them. They have no prompt x-ray (that comes from a Spring AI advisor). | `AnthropicHttpClient.traced` |

Not in this module on purpose: real authentication and per-user quotas (use Spring Security or an API gateway), a shared rate-limit store for several instances (the limiter is in memory per instance), a circuit breaker and fallback model (module 15). `X-Forwarded-For` is not trusted, because any caller can forge it.

## Tests (run `./mvnw -pl 01-llm-fundamentals -am verify`, no API key needed)

| Test | Proves |
|---|---|
| `ArchitectureTest` | layer imports follow the dependency rule |
| `ConversationPolicyTest`, `ServicesWithFakePortsTest` | rules and use cases, with plain Java fakes |
| `ApiContractTest` | every endpoint's URL, status codes (200/400/404/502), JSON shapes and the SSE stream format, through Spring MVC; echoed keys are masked |
| `LabAccessFilterTest`, `RateLimiterTest` | key check, 401/429, which paths are guarded, per-client counting |
| `AnthropicHttpClientTest` | the adapter against a fake Anthropic server on localhost: headers, parsing, error mapping, retry rules, timeouts, caching and the trace span |

Live API checks (these call real models and cost a few cents): start the module, then
`python3 tools/bruno_check.py bruno/01-llm-fundamentals --port 8081` replays all 14 Bruno requests and evaluates every `assert` (status and body fields). It needs no Bruno CLI. Edit the assertions in `tools/playground_spec.py` and run `python3 tools/gen_playground.py`.

## Known limits (honest list)

* Streaming is shown as network chunks, not tokens: Claude's tokenizer is private, so only the provider's own counts are exact.
* The cost estimator multiplies the provider's token counts by list prices. Presets were read from the providers' official pages on 2026-12-18 (Claude Sonnet 5.5 $2 / $10, Opus 5.5 $4 / $20 from Anthropic; gpt-4o-mini $0.15 / $0.60 from OpenAI per million tokens). It ignores batch and caching discounts and was never compared with an actual invoice (that needs billing access this project does not have).
* Spring AI 2.1.1 drops temperature, top-p and top-k for every Claude model, so those runs bypass the ChatClient (direct HTTP).
* The page was checked at 1280x800, 768x1024 and 375x812 in dark and light themes, with keyboard focus and tap. It was not tested on real phones or other browsers.

## Files to read in order
1. `application/ChatService` - the smallest working use case: one question + system prompt, answered blocking or streamed. Then `api/ChatController` (`GET /chat`, `GET /chat/stream`, SSE ending with an `event: usage`).
2. `domain/port/LlmChat` and `infrastructure/springai/SpringAiLlmChat` - how the use case reaches the model without knowing Spring AI.
3. The lab use cases (`application/TokenService`, `SamplingService`, `ConversationService`, `ProviderComparisonService`, `ModelService`) and their controllers. Endpoints:

| Endpoint | What it does |
|---|---|
| `GET /lab/usage?q=` | Answer + the provider's real token counts (no system prompt). |
| `GET /lab/temperature?q=` | Two runs through Spring AI at 0.0 and 1.0. A no-op on Claude (Spring AI drops the setting), kept to show the warning. |
| `GET /lab/model` | Active provider/model + the provider-reported context window and output limit. |
| `GET /lab/models` | The models this key can use (provider list) + the configured one. |
| `POST /lab/count` | Free token count for any text (Anthropic's count_tokens endpoint). |
| `GET /lab/sampling-probe?model=` | Tries temperature, top_p, top_k directly against the provider for any model and reports which are rejected. |
| `GET /lab/claude-sampling?q=&model=&temperature=&topP=` | One Claude call WITH temperature (0 to 1) or top-p, sent straight to the HTTP API because Spring AI drops them. No ChatClient trace. |
| `POST /lab/chat` | A full message list (user/assistant turns + system) with an optional `maxTokens`. |
| `GET /lab/providers?q=` | Same prompt to Claude and OpenAI. |
| `GET /lab/openai-sampling?q=&temperature=&topP=` | One OpenAI call with a real temperature/top-p. |
| `GET /lab/config` | The configured `max-tokens`. |

Input caps: chat, stream, usage and the Spring AI temperature demo accept up to 20,000 characters; the other lab endpoints 2,000.

## Run
Put `ANTHROPIC_API_KEY` in the git-ignored `.env` at the repo root (IntelliJ and `scripts/start-all.sh 01` both read it), run `LlmFundamentalsApplication`, open `http://localhost:8081/`.

## The page (`static/index.html`)
One screen, no page scroll on desktop. A shared prompt bar feeds the left tabs; the right pane follows whatever you do.

| Left tab | README concept it covers |
|---|---|
| Reply | Streaming (SSE) vs waiting: when do you first see words? Each colour is one streamed chunk (a chunk holds several tokens). Also: system prompt. |
| Sampling | Temperature / top-p: pick any Claude model and probe what it accepts, a toy softmax simulator (invented numbers, not a model), and real cold (0.0) vs hot runs on OpenAI or on the selected Claude model. |
| Tokens | Tokens and cost per token: a real token counter for any text (English vs code vs numbers vs Hindi), four task shapes with real counts, and a cost estimator with prices you type. |
| Limits | Context window (real limits from the provider, a budget planner) and max-tokens (one prompt run under four caps; truncation shown). |
| Roles | System vs user vs assistant: edit a message list, run it, and compare with no system prompt or with no history to see that the model is stateless. |
| Providers | Provider differences: same prompt to Claude and OpenAI, with answers, token counts and latency side by side. |

| Right tab | What it shows |
|---|---|
| Live | A card per action: steps, running timer, result. |
| Journey / Timeline / What the model received | The recorded trace of the LAST action that started or finished (the "Showing" bar names it). Multi-run actions (Sampling, max-tokens, Roles, Providers) get chips, one per run. |

## Things this module teaches the hard way
* `max-tokens` is shared by hidden reasoning and the visible answer. At 1024 a 150-word task returned no text at all; it is 4096 now.
* A streamed chunk is not a token, and Claude's tokenizer is private, so the page shows only the provider's real counts.
* Temperature 0.0 does not guarantee identical text.
* **Claude Sonnet 5 / 5.5 reject any non-default `temperature`, `top_p` and `top_k`** (HTTP 400 "deprecated for this model"; re-checked 2026-12-18: 0, 0.5 and top_p 0.5 are refused, while temperature 1.0, the default, is accepted), but Sonnet 4.6, Opus 4.5 and Haiku 4.5 accept `temperature` OR `top_p` (never both together). Separately, Spring AI 2.1.1 drops all three for every Claude model and only logs a warning, so a Spring `ChatClient` call cannot apply them. The Sampling tab therefore calls the API directly (`AnthropicDirect`), and pays for it with no journey/trace.
* The model is stateless: the Roles tab shows "What is my name?" answered correctly only when the earlier turns are resent.
* Token counts from the count endpoint include fixed message framing (8 tokens measured here); the page subtracts it for text counts and says so.
* `lab.openai-model` (`gpt-4o-mini`) was confirmed by the trace on 2026-12-18; OpenAI model names change, so edit it in `application.yml` if a call is rejected. Per-request options replace the model default, so set `.model(...)` whenever you pass options. The page's toy simulator uses invented scores.
