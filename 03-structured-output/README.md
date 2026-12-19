# 03 - Structured Output

| Question | Answer |
|---|---|
| **What** | Make the LLM return typed Java objects (records) instead of free text, then check them. |
| **Why** | Downstream code needs reliable data, not prose. A reply that parses can still be wrong, so shape and truth are checked separately. |
| **When** | Extraction, classification, form filling, routing decisions. |
| **Where** | `ChatClient...call().responseEntity(MyRecord.class)` in one adapter class; business rules in `domain/rule/`. |
| **Who** | Your service consumes the record; the LLM fills it; domain experts own the rules. |
| **Which** | Java `record`s and enums for the shape, plain-Java rules for the truth. |
| **How** | Spring AI appends a JSON schema to the prompt, calls the model, parses the reply. A rule failure triggers one retry with the problems named. |

## Concepts to learn here
1. **Schema from a record**: `GET /schemas` shows what Spring AI appends to every prompt, with a token estimate. You pay for it on every call.
2. **Typed output**: `POST /extract` returns an `InvoiceData` with `BigDecimal` money.
3. **Shape is not truth**: `InvoiceRules` checks what parsing cannot (missing vendor, bad currency, negative total).
4. **Validate then retry**: with `retry: true` the problems are sent back once (`RetryMessage`). At most 2 attempts, because each costs tokens. Every attempt is returned so you can see it.
5. **Missing values**: the prompt says "use null, never invent". Observed with the real model: for an invoice with no currency it left `currency` null even after the retry, and the outcome was reported `valid: false`. That is "fail closed" working, not a bug.
6. **Enums**: `POST /triage`. Allowed values go into the schema; an unknown value fails parsing.
7. **Lists**: `POST /actions`. Zero, one or many items; an empty list is valid.
8. **Failure modes**: `POST /parse` (free) feeds model-like replies to the real parser: fences, chatty prefix, string for a number, cut-off JSON.
10. **Streamed structured output**: `POST /extract/stream`, `/triage/stream`, `/actions/stream` send server-sent events: many `delta` events (a fragment of JSON, not valid JSON yet), then one `result` (`value, violations, valid, usage, attempts`) or one `problem`. Always native. The text is parsed and the rules run only when the stream ENDS, after the stop reason is checked. **Retry works on a stream too, when you ask for it** (`"retry": true`, the same box as the blocking call): a rule failure sends a `retry` event (`violations`, `usage`) and a SECOND stream starts with the problems named to the model; the page strikes out the first attempt and shows the second below it, and `usage` in the result is the sum. At most 2 attempts. Only a rule failure is retried: a refusal, a token limit, an unparseable reply or a failed model call is reported as a `problem`, because asking again would not help or would hide a real failure. Checked live on 4 providers x 3 engines (12 runs, text with no currency): 11 retried and still broke the rule (the model is told never to invent a value), 1 (OpenAI on the SDK engine) was fixed by the second attempt; so a retry is a second chance, not a guarantee. A bad request is a plain 400 before any event. Honest expectation: a short object arrives in 7 to 11 pieces within a fraction of a second, so streaming mostly changes what you can SHOW (the JSON being written), not total time.
9. **Provider-native structured output**: add `"mode":"native"` to `/extract`, `/triage` or `/actions` (default `"prompt"`). The schema is no longer written into the prompt; it goes to Claude as a request field (`output_config.format`, type `json_schema`) and the provider constrains decoding to it, so fences, chatty prefixes, wrong types and missing keys cannot happen. `GET /schemas` shows both forms of each type. What native does **not** fix: values can still be wrong (the rules still run and the retry still works), a refusal or a `max_tokens` stop can leave non-matching text (checked first, reported as a failed attempt), and an enum value may come back with different capitalisation (then parsing fails loudly).

## Code structure (layered, ports and adapters)
```
com.aiengineering.structured_output
  StructuredOutputApplication
  api/              ExtractionController, SchemaController (the key, rate limit and error mapping come from `00-lab-guards`).
  application/      InvoiceService, TriageService, ActionItemService, SchemaService, ParseService, and ValidatingExtractor (the retry loop).
  domain/
    model/          InvoiceData, Triage, ActionItem, Category, Priority; Outcome, Attempt, Usage, UnparseableOutput...
    port/           StructuredLlm, SchemaProvider, JsonCodec.
    rule/           InvoiceRules, TriageRules, ActionRules, Json (fences), RetryMessage, Inputs. Pure Java.
  infrastructure/
    springai/       SpringAiStructuredLlm (the only .responseEntity() caller), BeanJsonCodec, BeanSchemaProvider, JsonProblems.
```
Dependency rule: `api -> application -> domain <- infrastructure`, enforced by `ArchitectureTest`.

| Want to... | Touch only |
|---|---|
| Add a target type | a record in `domain/model/`, rules in `domain/rule/`, a service and an endpoint |
| Change what counts as valid | `domain/rule/` |
| Change the retry policy | `ValidatingExtractor` (`MAX_ATTEMPTS`) and `RetryMessage` |
| Test a use case without a model | `ServicesWithFakePortsTest` (a scripted fake `StructuredLlm`) |

## Endpoints
| Endpoint | Cost | What it does |
|---|---|---|
| `GET /schemas` | free | JSON schemas (prompt form with token estimate, and the strict native form) |
| `POST /parse` | free | parse a model-like reply into an `InvoiceData`, then apply the rules |
| `POST /extract` | 1 call (2 with retry) | invoice text to `InvoiceData` (`mode`: `prompt` default, or `native`) |
| `POST /triage` | 1 call (2 with retry) | message to category, priority, summary |
| `POST /actions` | 1 call (2 with retry) | notes to a list of action items |
| `POST /extract/stream`, `/triage/stream`, `/actions/stream` | 1 call | the same, streamed as server-sent events (native only; `retry: true` starts a second stream if a rule fails) |

Extraction endpoints return `{value, violations, valid, attempts[], usage, mode}`; `mode` is `prompt` or `native`; a mode other than those two is a 400. A rule failure or an unparseable reply is HTTP 200 with `valid: false`; a bad request is 400; an upstream failure is 502 with a masked message.

## Production guards
Same as modules 01 and 02, from the shared library `00-lab-guards`: optional `X-Lab-Key`, 120 requests per minute per client, 400 for bad input (text 1 to 20000 characters), 502 masked, key-like text redacted.

## Tests (`./mvnw -pl 03-structured-output -am verify`, no API key needed)
89 tests (plus 63 in 00-plain-llm): `PlainEngineTest` (plain vs Spring AI codec parity, schema, structured call), `RulesTest`, `ServicesWithFakePortsTest` (including every retry path), `ConverterAdaptersTest` (the real Spring AI schema and parser), `ApiContractTest` (every endpoint through MockMvc, fake model), `LabAccessFilterTest`, `RateLimiterTest`, `ArchitectureTest`.
`PageWiringTest` checks the playground page without a browser: every element id its script looks up exists, every endpoint it calls is a real controller route, the script is valid JavaScript (`node --check`, skipped when node is missing) and the native, stream and compare controls are present. It does not click anything: the behaviour of the page was checked by hand in a browser.
Live check: `python3 tools/bruno_check.py bruno/03-structured-output --port 8083` (20 requests, 49 assertions; spends a few cents).

## Three engines (`app.llm.engine`)
The model call itself (`LlmChat`: engines, keys, retries, retired-model fallback) lives in the shared module `00-llm-engines`; this module owns what its topic teaches, how to ask for JSON and how to parse it. `springai` (default): `SpringAiStructuredLlm` asks Spring AI's `BeanOutputConverter` for the format text, sends through `LlmChat`, and parses the reply with the same converter (`BeanJsonCodec`, `BeanSchemaProvider`). `plain` and `sdk`: the same steps written by hand (schema from the record, appended to the system prompt, call, parse with Jackson): `SchemaPromptStructuredLlm`, `PlainJsonCodec`, `PlainSchemaProvider`. One class serves both because the only difference between them is how the request travels, and that is `LlmChat`'s job.

Difference to know: the instruction wording appended on `plain` and `sdk` is ours, not Spring AI's, and the schema is more compact, so replies can differ slightly. Parity tests check that both codecs agree on what parses and what fails.

**Switch at runtime, no restart:** the engine dropdown in the page header, or `POST /engine` with `{"engine":"plain"}` (`GET /engine` is free; the POST needs the lab key when one is set). Bruno: folder `bruno/00-llm-engines` (shared by modules 01 to 03; set its `enginePort` variable to this module's port). Tests: `PlainEngineTest`, `ApiContractTest`, `ArchitectureTest`.

## Known limits (honest list)
- Prompt mode (the default) relies on the prompt plus parsing, so replies can still be malformed; that is why the loop exists. Native mode removes that class of failure, on Claude (`output_config.format`) and on OpenAI (`response_format: json_schema`, strict). The **provider badge** in the page header (or `POST /provider {"provider":"openai"}`) switches which one answers, the engine badge picks how it is reached; both combine, so every mode runs on 2 providers x 3 engines (all checked live). **OpenCode and AICredits are in the same dropdown** when their key is in `.env` (`lab.provider-switch.gateways: true` in `application.yml`; defaults in `00-llm-engines`), on all three engines: 13 `/extract` runs live (prompt and native), 12 valid; the one invalid run (OpenCode, SDK engine, native: `total is missing`) was a model answer, not an error, and 2 of 3 repeats were valid (a reasoning model, sample of 3, not a benchmark). Whether a gateway's model honours a strict JSON schema is the gateway's choice: nothing here guarantees it, which is what the rules and the retry are for. Measured on OpenAI (`gpt-4o-mini`, plain engine, 6 runs each, one text): prompt 1.69 s median, 209 input tokens; native 1.63 s, 199 input tokens, 6/6 valid both ways. On Claude the same test gave prompt 0.97 s / 330 tokens and native 1.43 s / 611 tokens: OpenAI's native mode added no input tokens here, Claude's added many. One text and six runs is a sample, not a benchmark. Differences handled in `00-llm-engines`: a refusal arrives in `message.refusal` (reported as stop reason `refusal`; Spring AI does not surface that field, so there empty text is the signal), `prompt_tokens` includes cached tokens (each adapter subtracts them so "input tokens" means the same everywhere). **API journal**: every call is traced end to end on both providers and all three engines (checked on 60 live traces: HTTP 200, code-call tree, model span with provider, engine, tokens and stop reason, nested HTTP step, captured prompt). A streamed call is one journal entry marked `(streamed)`. Two honest limits: for OpenAI on Spring AI the HTTP step times the whole stream exchange (its streaming client reports none, so the journal's `streaming` phase there is near 0 and `api wait` holds the time), and a stream has no per-chunk spans.
- Native schemas are strict: `additionalProperties:false`, every key required, nulls as `anyOf`. `RecordSchema.strictOf` handles nested records and lists of records (inlined, checked live) but refuses a recursive type with the cycle path, because the provider takes no recursive schemas. Also unsupported by the provider: `oneOf`, numeric and string-length limits. A nested record is a required object unless its component carries `@MayBeAbsent`, which makes it `anyOf [object, null]` (checked live: the model answers `null` when the text names no such thing).
- Enum names are read ignoring case ("billing" is read as BILLING); an unknown name still fails.
- **Measured cost** (one invoice, Sonnet 5.5, 6 runs each after a warm-up): median latency 1.60 s prompt vs 1.59 s native; input tokens 434 prompt vs 583 native (+149, although the schema text is out of the prompt: the provider adds its own instructions, so do not assume native is cheaper); output tokens 65 vs 64. A schema the API had never seen took about 3.1 s on its first call and about 1.7 s after (single sample).
- `ActionItem.due` is free text, not a date. Parsing dates is a separate rule you would add.
- Retry feedback may not help when the information is genuinely absent (see concept 5).

## Run
Put `ANTHROPIC_API_KEY` in the git-ignored `.env`, run `StructuredOutputApplication`, open `http://localhost:8083/`.
