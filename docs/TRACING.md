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

## Where does the time go? (the `phases` line and a profiler recipe)

Every entry starts with a `time` line that splits the total, and every model step has a `phases` line under it. Both come from a real first call to module 01 (`GET /chat`):

```
time     : total 4.1 s   |   api wait 3.2 s (79%)   |   library work 0 ms (0%)   |   your code 157 ms (4%)   |   cold start 704 ms (17%, first call to api.anthropic.com)   |   1 model call, 1 http call, 5 methods
flow     : start     took     layer                           call
           +10 ms    4.1 s    [llm-engines/springai]                  SpringAiLlmChat.complete(ChatRequest)
           +76 ms    3.9 s    [model/anthropic]                         Claude claude-sonnet-5-5   via Spring AI   35 in / 339 out tokens   end_turn
           +611 ms   3.2 s    [http]                                      via api.anthropic.com   HTTP 200
                                                                          phases   prepare 535 ms  |  api wait 3.2 s  |  finish 169 ms   (first call to api.anthropic.com since the app started: includes one-time Java warm-up)
```
(The flow rows above the model step are left out here: controller, service, fallback and router. See the README for the full entry.)

**The `time` line** (parts add up to the total; overlapping steps are merged):
- **api wait**: HTTP calls to the provider (DNS, connect, TLS, sending, the server working, the first reply bytes).
- **library work**: time inside a model, tool or search step that is not waiting: Spring AI or SDK code building the request and reading the reply.
- **your code**: time outside any step: your own methods and validation.
- **cold start**: only on the first call to a provider since the app started. The one-time Java warm-up inside that call (prepare plus finish of that call). It is taken out of library work, so nothing is counted twice.

**The `phases` line** splits one model step by its HTTP call:
- **prepare**: your Java and the AI libraries building the request, before it leaves (model step start to HTTP start).
- **api wait**: the HTTP call itself.
- **finish**: Java code after the reply arrived (reading and converting it). In a streamed call this part is called **streaming**: the HTTP step ends when the reply starts, and the rest is the tokens arriving.
- All of it is subtraction of timestamps the trace already holds, so there is no extra overhead. On the first call, `cold start` in the `time` line is the prepare plus finish of that call.

**What was measured (module 01, 2026-12-19, one cold call, Java Flight Recorder at 1 ms sampling):** the first call after start had prepare 534 ms. In that window the request thread was running Java code (152 samples, 124 of them JDK internals such as `java.lang.invoke` lambda and class set-up, 24 in `com.anthropic`) and there was no network traffic. The next calls showed prepare 1 to 6 ms. So the "gap" is one-time Java warm-up, not the network. The first call to each provider pays it once, which is why the journal marks it.

**What the journal cannot split:** the inside of `api wait` (DNS, TCP connect, TLS, waiting for the model). The Anthropic client builder only accepts interceptors, which cannot see those phases, so no always-on hook is possible without extra dependencies. Use the profiler when you need it. It is built into the JDK, needs no installation, and the socket events hold only host, port, byte counts and times (never headers or bodies):

```bash
# 1. start the module with a flight recording (socket events at 0 ms threshold)
java -XX:StartFlightRecording:filename=cold.jfr,jdk.SocketRead#threshold=0ms,jdk.SocketWrite#threshold=0ms \
     -jar 01-llm-fundamentals/target/01-llm-fundamentals-1.0.0-SNAPSHOT.jar
# 2. make ONE call, then save the recording (use the app's process id)
jcmd <pid> JFR.dump name=1 filename=cold.jfr
# 3. list the long waits on the provider's socket: this is the time spent waiting for the model
jfr print --events jdk.SocketRead cold.jfr | awk '/jdk.SocketRead/{r=1} /startTime/{t=$3} /duration =/{d=$3; u=$4} /host =/{h=$3} /^}/{ if (r && h ~ /anthropic|openai/ && ((u=="ms" && d>=50) || u=="s")) print t, d, u, h; r=0; h=""}'
```

In the measured cold call this printed one line: a 784 ms read on `api.anthropic.com`, the model working. Reading the same recording by time: the first socket write to the provider (the TLS hello) came 139 ms after the HTTP step started, which includes DNS and TCP connect (inferred: those have no socket event), then roughly 110 ms of TLS handshake (approximate), then the 784 ms wait. For CPU detail add `jdk.ExecutionSample#period=1ms` to the recording and read it with `jfr print --events jdk.ExecutionSample`. Do not run a recording in production without a retention plan: execution samples contain stack traces.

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
