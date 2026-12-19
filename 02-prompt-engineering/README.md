# 02 - Prompt Engineering

| Question | Answer |
|---|---|
| **What** | Designing the instructions given to an LLM so it behaves reliably, and measuring what each technique costs. |
| **Why** | Prompt quality is the cheapest lever for accuracy, safety and cost. Every technique here has a price in tokens that the page shows. |
| **When** | Every time you add or change an AI feature. Prompts are versioned like code. |
| **Where** | External `.st` template files in `src/main/resources/prompts/` and few-shot examples in `src/main/resources/examples/` (not hard-coded strings). |
| **Who** | AI engineers write; domain experts review the template and example files; QA evaluates (see module 13). |
| **Which** | Templates and versions, A/B routing, role prompting, delimiters, zero-shot vs few-shot, chain-of-thought. |
| **How** | `PromptTemplate` renders variables into text; a `LlmChat` port sends it; answers come back with token counts. |

## Concepts to learn here
1. **Templates**: a prompt is a file with `{placeholders}`. `POST /prompts/render` shows the exact text for free.
2. **Versions and A/B**: `summarize-v1.st`, `summarize-v2.st`. The active one is `app.prompts.summarize-version`. With `app.prompts.ab.percent` above 0, a caller's `userKey` is hashed to a bucket (0-99), so a user always lands on the same version.
3. **Role prompting**: the same text under several roles (`POST /roles`).
4. **Delimiters**: user text is fenced in `<text>...</text>`. A closing tag inside the data is neutralised (`Delimiters.fence`). A fence helps; it is not a security boundary (module 12).
5. **Zero-shot vs few-shot**: examples from `examples/tickets.txt` are replayed as earlier user/assistant turns. The label is checked against an allowed list; anything else is shown as `UNPARSEABLE`.
6. **Chain-of-thought**: ask for steps and a final `ANSWER:` line, split server-side. Compare output tokens against direct mode. Current Claude models may reason internally even in direct mode, so measure, do not assume.

## Code structure (layered, ports and adapters)
```
com.aiengineering.prompt_engineering
  PromptEngineeringApplication
  api/              PromptController, ClassifyController, TechniqueController (the key, rate limit and error mapping come from `00-lab-guards`).
  application/      PromptService, ClassifyService, ReasoningService, RoleService, DelimiterService. One per use case.
  domain/
    model/          Plain records: ChatRequest, ChatOutcome, RenderedPrompt, Example, results...
    port/           LlmChat, TemplateStore, TemplateRenderer, ExampleStore.
    rule/           Inputs, Delimiters, Routing (A/B), Labels, Reasoning. Pure Java.
  infrastructure/
    springai/       SpringAiLlmChat (the only ChatClient user), SpringAiTemplateRenderer, ChatResponses.
    resource/       ClasspathTemplateStore, ClasspathExampleStore (read the .st and .txt files).
```
Dependency rule: `api -> application -> domain <- infrastructure`, enforced by `ArchitectureTest` (same rules as module 01).

| Want to... | Touch only |
|---|---|
| Add a summarize version | a new `prompts/summarize-v3.st` file (found automatically; start an A/B with `app.prompts.ab.*`) |
| Add few-shot examples | `examples/tickets.txt` (`LABEL|text`) |
| Add a technique | a service in `application/`, an endpoint in `api/` |
| Change an input limit | `domain/rule/Inputs` |

## Endpoints
| Endpoint | Cost | What it does |
|---|---|---|
| `POST /prompts/render` | free | the exact prompt for text, role, maxWords, version, userKey |
| `GET /prompts/versions` | free | files found, active version, A/B setting |
| `POST /summarize` | 1 call | render, then ask the model; returns the prompt, answer and token usage |
| `POST /roles` | 1 call per role (max 4) | same text, several roles |
| `POST /delimiters/preview` | free | the fenced and the unfenced prompt |
| `POST /delimiters` | 2 calls | both prompts sent to the model |
| `GET /classify/examples` | free | the few-shot examples |
| `POST /classify` | 1 call | zero-shot or few-shot (`fewShot`: true/false) |
| `POST /reason` | 1 call | direct or `stepByStep` |

## Production guards
Same guards as modules 01 and 03, from the shared library `00-lab-guards` (configured by `lab.security.*`; here every API path is guarded except `GET /engine`): optional `X-Lab-Key` (`LAB_API_KEY`), 120 requests per minute per client (`lab.security.rate-limit-per-minute`), 400 for bad input, 502 with a masked message for upstream failures, API-key-like text redacted. Input is validated before any model call: text up to 20000 characters, a role of plain words (it is pasted into the prompt), a version like `v2`, at most 4 roles.

## Tests (`./mvnw -pl 02-prompt-engineering -am verify`, no API key needed)
51 tests: `PlainEngineTest` (plain vs Spring AI renderer parity, plain chat adapter), `RulesTest` (pure rules), `ServicesWithFakePortsTest` (every use case with fake ports), `ResourceAdaptersTest` (real template and example files, real Spring AI renderer), `ApiContractTest` (every endpoint through MockMvc, fake model), `LabAccessFilterTest`, `RateLimiterTest`, `ArchitectureTest`.
Live check with the real model: `python3 tools/bruno_check.py bruno/02-prompt-engineering --port 8082` (14 requests, 40 assertions; spends a few cents).

## Three engines (`app.llm.engine`)
The model call itself (`LlmChat`: Spring AI, plain HTTP or the official SDK, plus the retired-model fallback) lives in the shared module `00-llm-engines`; this module owns only what its topic teaches, the template renderers. `springai` (default): `SpringAiTemplateRenderer` (`PromptTemplate`). `plain`: `PlainTemplateRenderer` (`Templates.render`). `sdk`: the SDK has no template feature, so it reuses the plain renderer. The renderers are tested for identical output on every shipped template, including awkward characters.

**Switch at runtime, no restart:** the engine dropdown in the page header, or `POST /engine` with `{"engine":"sdk"}` (`GET /engine` is free; the POST needs the lab key when one is set). The API journal shows `via Anthropic SDK` on the model line. Bruno: folder `bruno/00-llm-engines` (shared by modules 01 to 03; set its `enginePort` variable to this module's port). Tests: `PlainEngineTest` (renderer parity), `ApiContractTest`, `ArchitectureTest`.

## Known limits (honest list)
- The rate limiter is in memory per instance. The access key is a safety net, not authentication.
- Model replies vary between runs. The page and tests assert on structure and rules, not on exact wording. Whether a model obeys a hidden instruction differs by model and run.
- Claude Sonnet 5.x rejects a non-default temperature, so no sampling controls here (see module 01).

## Run
Put `ANTHROPIC_API_KEY` in the git-ignored `.env`, run `PromptEngineeringApplication`, open `http://localhost:8082/`. With `LAB_API_KEY` set, run `localStorage.labKey = '...'` once in the browser console.
