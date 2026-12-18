# Reading the end-to-end trace (debug logs)

Every module prints a trace to its console (IntelliJ **Run** window). Nothing to enable: it is on at DEBUG for learning.

## How to follow ONE request
1. Press Send on a playground page: the result shows **trace id `ab12cd34`** (also returned as the `X-Trace-Id` response header).
2. In the IntelliJ console press `Ctrl+F` and search the id. Every log line of that request carries `[ab12cd34]`.
3. Read top to bottom. Indentation = nesting.

## What each logger shows
| Logger (in the line) | Meaning |
|---|---|
| `trace.http` | `->` request in, `<-` status and total time |
| `trace.observation` | Spring AI layers: `>` start, `<` end + duration. Nested: chat client > advisors > vector query / model call > HTTP to provider |
| `SimpleLoggerAdvisor` | the FULL prompt sent and the FULL response (shows exactly what the model saw, incl. RAG context and history) |
| `DefaultToolCallingManager`, `MethodToolCallback` | the model asked for a tool; your method ran |
| our classes (`RagQueryService`, `AgentLoop`, ...) | numbered, plain-English steps with the *why* |

## Example (capstone: "Where is order ORD-1001 and what is the return window?")
```
-> POST /api/chat
  > spring.ai.chat.client                          chat client starts; advisors run in order
    ...> db.vector.client.operation                RAG: question is embedded ...
        > okhttp.requests  host=api.openai.com 420 ms   ... by OpenAI (embedding call)
      < db.vector.client.operation 439 ms          ... and pgvector returns the closest chunks
    > okhttp.requests  host=api.anthropic.com 1034 ms   first Claude call: it decides to use a tool
    Executing tool call: getOrderStatus            Spring AI runs YOUR @Tool method
    TOOL CALLED by the model: getOrderStatus(orderId=ORD-1001)
    > db.vector... > okhttp api.openai.com         the advisor chain runs again for the follow-up turn
    > okhttp.requests  host=api.anthropic.com      second Claude call: final answer using the tool result
<- HTTP 200 in 3.9 s
```
Learning points: one user question can cost **several** model/embedding calls (tools loop); latency is dominated by the provider calls.

## Turn it down / off
In a module's `application.yml`:
```yaml
logging.level.org.springframework.ai: INFO     # hides prompts/responses and Spring AI internals
logging.level.trace.observation: INFO          # hides the nested timing trace
logging.level.com.aiengineering: INFO          # hides our step logs
```
Production: keep `trace.http` (ids and timings), drop prompt/response logging (personal data, secrets).

## Safety notes
- DEBUG prompts/responses can contain personal data. Never ship DEBUG of `org.springframework.ai` to shared log stores.
- Do NOT enable HTTP wire logging for the provider clients: it prints the `Authorization` header (your API key).
- Incoming `X-Trace-Id` is accepted only if it matches `[A-Za-z0-9_-]{1,64}` (prevents log injection).

Code: shared library `00-trace-logging` (auto-configured into every module).

---

# Lab pages (redesigned UI)

Modules **18, 01 and 06** have a redesigned page built on a shared kit (`00-trace-logging/src/main/resources/static/labkit/`).
The other 15 modules still use the generated playground pages until they are migrated.

| Piece | What it shows | Where the data comes from |
|---|---|---|
| Course map | 18 modules as stations on four lines; solid = running now, dashed ring = you are here | a no-cors ping of each port's `/actuator/health` |
| Predict before you send | you guess an outcome, the real result scores it; streak is kept in the browser (`localStorage`) | the trace of the request you just made |
| Journey strip | which stages ran (request, guard, memory, embed, search, model, tool, answer), with counts and time | spans of the trace |
| Replay | scrub or play the stages one by one | spans of the trace |
| Timeline | waterfall of embed / search / model / tool calls; tick "framework spans" for every internal step | spans of the trace |
| X-ray | the final prompt split into layers (system, memory, tools, retrieved context, tool exchange, your message) | prompt snapshots of the trace |

## The trace API
`GET /trace/{traceId}` (in every module that has the library) returns `{id, method, path, status, totalMs, finished, spans[], prompts[]}`.
The id is the `X-Trace-Id` response header of the request. The newest 50 requests are kept in memory; older ids return 404.

Classes: `TraceStore` (memory), `TraceSpanHandler` (turns Micrometer observations into spans), `PromptCaptureAdvisor` (snapshots the prompt),
`TraceController` (the endpoint), `RequestTraceFilter` (creates the id and total time).

## Honest limits
- The x-ray split is a teaching view: layers are guessed from message roles and known markers, token counts are characters / 4.
  The provider's real input-token count is shown next to it and is usually higher (formatting, tool schemas).
- Streaming (`/chat/stream`) returns the HTTP response at once and the model keeps working, so the page reports the longer real duration.
- Spans only exist for work that happens inside Spring AI observations. Your own plain Java code does not appear unless it is observed.

## Safety (read before using outside your laptop)
`/trace/{id}` returns prompts and answers **without any login**. That is fine for local learning and wrong for a shared server.
Switch it off with `lab.trace.enabled=false` (property or environment variable) and drop the library's DEBUG logging.
Trace ids are validated against `[A-Za-z0-9_-]{1,64}` before lookup.
