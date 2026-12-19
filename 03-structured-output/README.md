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
| `GET /schemas` | free | JSON schemas and token estimates |
| `POST /parse` | free | parse a model-like reply into an `InvoiceData`, then apply the rules |
| `POST /extract` | 1 call (2 with retry) | invoice text to `InvoiceData` |
| `POST /triage` | 1 call (2 with retry) | message to category, priority, summary |
| `POST /actions` | 1 call (2 with retry) | notes to a list of action items |

Extraction endpoints return `{value, violations, valid, attempts[], usage}`. A rule failure or an unparseable reply is HTTP 200 with `valid: false`; a bad request is 400; an upstream failure is 502 with a masked message.

## Production guards
Same as modules 01 and 02, from the shared library `00-lab-guards`: optional `X-Lab-Key`, 120 requests per minute per client, 400 for bad input (text 1 to 20000 characters), 502 masked, key-like text redacted.

## Tests (`./mvnw -pl 03-structured-output -am verify`, no API key needed)
50 tests: `PlainEngineTest` (plain vs Spring AI codec parity, schema, structured call), `RulesTest`, `ServicesWithFakePortsTest` (including every retry path), `ConverterAdaptersTest` (the real Spring AI schema and parser), `ApiContractTest` (every endpoint through MockMvc, fake model), `LabAccessFilterTest`, `RateLimiterTest`, `ArchitectureTest`.
Live check: `python3 tools/bruno_check.py bruno/03-structured-output --port 8083` (11 requests, 32 assertions; spends a few cents).

## Three engines (`app.llm.engine`)
The model call itself (`LlmChat`: engines, keys, retries, retired-model fallback) lives in the shared module `00-llm-engines`; this module owns what its topic teaches, how to ask for JSON and how to parse it. `springai` (default): `SpringAiStructuredLlm` asks Spring AI's `BeanOutputConverter` for the format text, sends through `LlmChat`, and parses the reply with the same converter (`BeanJsonCodec`, `BeanSchemaProvider`). `plain` and `sdk`: the same steps written by hand (schema from the record, appended to the system prompt, call, parse with Jackson): `SchemaPromptStructuredLlm`, `PlainJsonCodec`, `PlainSchemaProvider`. One class serves both because the only difference between them is how the request travels, and that is `LlmChat`'s job.

Difference to know: the instruction wording appended on `plain` and `sdk` is ours, not Spring AI's, and the schema is more compact, so replies can differ slightly. Parity tests check that both codecs agree on what parses and what fails.

**Switch at runtime, no restart:** the engine dropdown in the page header, or `POST /engine` with `{"engine":"plain"}` (`GET /engine` is free; the POST needs the lab key when one is set). Bruno: folder `bruno/00-llm-engines` (shared by modules 01 to 03; set its `enginePort` variable to this module's port). Tests: `PlainEngineTest`, `ApiContractTest`, `ArchitectureTest`.

## Known limits (honest list)
- Constrained decoding (provider-enforced schemas) is not used; Spring AI's prompt-based schema plus parsing is. Replies can still be malformed, which is why the loop exists.
- `ActionItem.due` is free text, not a date. Parsing dates is a separate rule you would add.
- Retry feedback may not help when the information is genuinely absent (see concept 5).

## Run
Put `ANTHROPIC_API_KEY` in the git-ignored `.env`, run `StructuredOutputApplication`, open `http://localhost:8083/`.
