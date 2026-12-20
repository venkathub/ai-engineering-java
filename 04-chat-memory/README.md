# 04 - Chat Memory

| Question | Answer |
|---|---|
| **What** | Give a stateless LLM a "memory" of the conversation. |
| **Why** | LLM APIs forget everything between calls. The model knows only what THIS request carries, so your code must send the history again. |
| **When** | Any multi-turn chat. Trim once history costs too much or nears the context window. |
| **Where** | `ChatService` runs the turn; `ConversationStore` keeps the history (Postgres by default); `HistorySelector` chooses what is sent, by the strategy the request names. |
| **Who** | A conversation belongs to a user: the storage key is user + conversation id, so users cannot read each other's chats. |
| **Which** | Four strategies: `window` (last N messages), `tokens` (what fits a token budget), `summary` (old turns folded into a stored summary), `springai` (Spring AI's own `MessageWindowChatMemory`). |
| **How** | Load the stored turns, trim, call the model with system prompt + kept turns + new message, then save the question and the answer together. Blocking or streamed. |

## Concepts to learn here
1. **The model is stateless**: `POST /conversations/{id}/messages` with `"memory": false` sends only your message. Ask "What is my name?" with memory on, then off.
2. **Memory is a message list**: `POST /conversations/{id}/preview` (free) returns the exact list the next call would carry: kept history, then your message. Nothing else reaches the model.
3. **History costs tokens on every turn**: each answer carries `usage.inputTokens`. It grows turn by turn, because earlier turns travel again. `estimatedTokens` is a free estimate (about 4 characters per token); the provider's count is the real one.
   Measured with the real model (single run): turn 1 cost 43 input tokens; turn 2, a shorter question, cost 108, because turn 1 and its 96-token answer travelled again. The same question with memory off cost 44, and the model answered that it did not know the name.
4. **Sliding window**: `"window": N` sends at most the last N stored messages (default `app.memory.window`, 20). The result says `historySent` and `historyDropped`.
5. **A window never starts on an answer**: if the cut lands on an assistant message, that message is dropped too, so the model never sees an answer without its question. With 4 stored messages and `window: 3`, 2 are sent.
6. **Trimming is not deleting**: the store keeps every turn; the window limits what is SENT. Widen the window and the old turns are back.
7. **Isolation**: a conversation is found by user AND id. Send `X-User-Id: ravi` with the same id and you get a separate, empty conversation. The header is **not authentication** (any caller can send any value); in production the user comes from the login.
8. **Save after the call, both messages together**: a failed model call writes nothing, so the history never holds a question without an answer. An empty answer is not saved either: the provider would reject it on every later call.
9. **Where memory lives**: `app.memory.store=jdbc` (Postgres table `chat_memory_turn`, survives a restart, shared by all instances) or `memory` (a map in this JVM, gone on restart).
10. **Forgetting**: `DELETE /conversations/{id}` removes the history and its summary. Safe to repeat.
11. **Token budget** (`"strategy": "tokens"`, `"budget": N`): a window counts messages, but messages differ in size. The budget keeps the newest messages whose estimated tokens fit N (default `app.memory.token-budget`, 400). The kept part is an unbroken tail: one long message pushes out everything before it, because a history with a hole is a different conversation.
12. **Summarising** (`"strategy": "summary"`): window and budget forget whatever they drop. Here old turns are folded into a running summary by a second model call, and the summary travels in the system prompt while the newest `window` messages travel word for word. The summary is stored per conversation and reused; a new one is written only when more than `window` + `summaryBatch` (4) messages are waiting, so most turns pay nothing extra. The result shows `summary`, `summarisedMessages` and `summaryUsage` (the tokens of the extra call, zero when the summary was reused). A summary can lose detail, and it is model-written text: the summarising prompt tells the model to treat the conversation as data, not as instructions.
13. **Compare before you pay**: `POST /conversations/{id}/compare` (free) shows the same message under `all`, `window`, `tokens` and `summary`: stored messages sent, not sent, and estimated tokens.
14. **Streaming with memory**: `POST /conversations/{id}/messages/stream` sends the answer as server-sent events (`delta` many times, then one `result` or `problem`). The turn is saved only when the stream ends with a complete answer. A stream that breaks, an empty answer, or a caller who disconnects leaves the turn unsaved: half an answer is not an answer. If the answer was complete but the save itself failed, the `problem` event says exactly that, so a database fault is not blamed on the model.
15. **Spring AI's memory, side by side** (`"strategy": "springai"`): the real `MessageWindowChatMemory`, running on this module's store through a small `ChatMemoryRepository` adapter. The difference to see: it **evicts on save**. Whatever falls out of its window is deleted from the store, so `storedMessages` can go down, and widening the window later brings nothing back. The other three strategies never delete. Like this module's window, Spring AI 2.1.1 moves its cut forward to a user message. One consequence: with a window of 1 it would keep nothing and erase the conversation on every turn, so this module asks for at least 2. In an application you would normally let `MessageChatMemoryAdvisor` call it for you inside `ChatClient`; here it is called directly, so the load and the save stay visible as journal lines.

## Follow one turn in the API journal
The journal (`logs/api-journal-04-chat-memory.log`, and the console) shows the four steps of a turn as lines under `ChatService.send`:
```
[chat-memory/api]                    ConversationController.send(...)
[chat-memory/application]              ChatService.send(...)
[chat-memory/application]                HistorySelector.recall(ConversationKey,TurnOptions,boolean)
[chat-memory/infrastructure.jdbc]          JdbcConversationStore.history(ConversationKey)   1. load
[chat-memory/application]                  SlidingWindowTrimmer.select(List,int)            2. trim
[chat-memory/infrastructure.llm]         LlmChatAssistant.reply(String,List)                3. call (the model lines follow, with tokens)
[chat-memory/infrastructure.jdbc]        JdbcConversationStore.append(ConversationKey,List) 4. save
```
With `"memory": false` the recall and the save are missing. On a preview or a compare, steps 3 and 4 are missing. The prompt section of the entry shows the message list the model received.

What changes per strategy (step 2):
| Strategy | Lines under `HistorySelector.recall` | Save line |
|---|---|---|
| `window` | `SlidingWindowTrimmer.select` | `JdbcConversationStore.append` |
| `tokens` | `TokenBudgetTrimmer.select` | `JdbcConversationStore.append` |
| `summary` | `JdbcSummaryStore.find`; when a summary is due also `Summariser.summarise` (with its own `LlmChatAssistant.reply`, a second model call) and `JdbcSummaryStore.save` | `JdbcConversationStore.append` |
| `springai` | `SpringAiWindowMemory.recall` | `SpringAiWindowMemory.remember`, then `JdbcConversationStore.replace` (the eviction) and `JdbcSummaryStore.delete` |

A streamed turn shows `ChatService.stream` and `LlmChatAssistant.stream` in place of `send` and `reply`. With `MEMORY_STORE=memory` the store lines read `InMemoryConversationStore` and `InMemorySummaryStore`.

## Code structure (layered, ports and adapters)
```
com.aiengineering.chat_memory
  ChatMemoryApplication
  api/              ConversationController (the key, rate limit and error mapping come from `00-lab-guards`).
  application/      ChatService (the turn: load, trim, call, save; blocking and streamed), HistorySelector (one strategy per request),
                    SlidingWindowTrimmer, TokenBudgetTrimmer, Summariser, MemoryDefaults.
  domain/
    model/          Turn, Role, ConversationKey, Strategy, Summary, Recall; SendResult, Outgoing, Comparison, TurnEvent, Reply, Usage...
    port/           ConversationStore, SummaryStore, HistoryTrimmer, ManagedMemory, Assistant.
    rule/           SlidingWindow, TokenBudget, SummaryPlan, SummaryPrompt, TokenEstimate, Inputs. Pure Java.
  infrastructure/
    jdbc/           JdbcConversationStore, JdbcSummaryStore (each table and its SQL in one class).
    memory/         InMemoryConversationStore, InMemorySummaryStore.
    springai/       SpringAiWindowMemory, StoreBackedChatMemoryRepository (Spring AI's memory on this module's store).
    llm/            LlmChatAssistant (turns to the message list of `LlmChat`, from `00-llm-engines`).
```
Dependency rule: `api -> application -> domain <- infrastructure`, enforced by `ArchitectureTest`.

| Want to... | Touch only |
|---|---|
| Change how history is trimmed | `domain/rule/SlidingWindow` or `TokenBudget`; a new strategy is a `Strategy` value plus a branch in `HistorySelector` |
| Keep history somewhere else (Redis, a file) | a new `ConversationStore` adapter; run `ConversationStoreContract` against it |
| Change when a summary is written, or its wording | `domain/rule/SummaryPlan`, `SummaryPrompt` |
| Change the system prompt or the defaults | `app.memory.system`, `window`, `token-budget`, `summary-batch` in `application.yml` |
| Fix a model call, a timeout or a retry | `00-llm-engines`, not this module |
| Test a turn without a model or a database | `ChatServiceTest` (scripted `Assistant`, in-memory store) |

## Endpoints
| Endpoint | Cost | What it does |
|---|---|---|
| `POST /conversations/{id}/messages` | 1 call (2 when a summary is due) | one turn. Body `{message, memory, strategy, window, budget}`; only `message` is required |
| `POST /conversations/{id}/messages/stream` | same | the same turn as server-sent events: `delta {text}`, then `result` (the fields of a normal turn) or `problem {message}` |
| `POST /conversations/{id}/preview` | free | same body; the message list that would be sent, with a token estimate. Says `summaryDue` when sending would first write a summary |
| `POST /conversations/{id}/compare` | free | body `{message, window, budget}`; every strategy side by side |
| `GET /conversations/{id}/messages` | free | everything stored, oldest first |
| `DELETE /conversations/{id}` | free | forget the conversation |
| `GET /conversations` | free | the caller's conversations and their sizes |
| `GET /memory` | free | store kind, strategies, default window and budget, limits, system prompt |

All take the optional `X-User-Id` header (missing means the shared user `anonymous`). A send returns `{conversationId, user, answer, memory, strategy, historySent, historyDropped, storedMessages, window, budget, estimatedTokens, usage, finishReason, store, summary, summarisedMessages, summaryUsage}`. Limits: message 4000 characters, window 0 to 100 (2 to 100 for `springai`), budget 0 to 100000, ids `[A-Za-z0-9._-]{1,64}`.

## Production guards
Same as modules 01 to 03, from the shared library `00-lab-guards`: optional `X-Lab-Key`, 120 requests per minute per client, 400 for bad input, 502 masked, key-like text redacted. Every conversation path is guarded, reads included: stored chats are private even when reading them costs no tokens. SQL values are bind parameters, never part of the SQL text.

## Tests (`./mvnw -pl 04-chat-memory -am verify`, no API key and no Docker needed)
144 tests: `RulesTest` and `TrimmingRulesTest` (window, token budget, when to summarise, the summary's wording, limits), `ChatServiceTest`, `StrategiesTest` and `StreamingTest` (the turn under every strategy, compare, streams that finish, break or are abandoned, with a scripted model), `ConversationStoreContract` and `SummaryStoreContract` run by the in-memory and the JDBC stores (JDBC on H2 in PostgreSQL mode), `SpringAiWindowMemoryTest` (Spring AI's real memory class, so an upgrade that changes its eviction is noticed), `LlmChatAssistantTest`, `ApiContractTest` (JSON shapes, SSE events, status codes, masked errors), `SecurityPolicyTest`, `PageWiringTest` (the page's element ids, the routes it calls, valid JavaScript), `ArchitectureTest`.
Checked by hand on real Postgres 17: both tables are created, and history, preview, compare, list and delete return seeded rows correctly. The lab page was clicked through in a browser for the free tabs (what is sent, strategies, stored, isolation).
Live check: `python3 tools/bruno_check.py bruno/04-chat-memory --port 8084` (25 requests; 8 of them call the model, 9 model calls in all). Run on 2026-12-20 on Sonnet 5.5 with the Postgres store and the Spring AI engine: 105 of 105 assertions passed. After the review fixes (below) the collection was run once more on the Spring AI engine: 106 of 106, the extra assertion being the true dropped count on the Spring AI turn. The same 25 requests were then run on the `plain` and `sdk` engines (switched with `POST /engine`): 105 of 105 on each. The journal shows the engine on every entry (`PlainLlmChat` / `via plain Java`, `SdkLlmChat` / `via Anthropic SDK`).

Measured in the Spring AI run (single run, so read the numbers as an example, not a benchmark). The other two engines gave the same picture with different answer lengths, for example the summarising call cost 361 / 135 tokens on `plain` and 345 / 151 on `sdk`:
| Request | Strategy | Stored messages sent | Model calls | Tokens (in / out) |
|---|---|---|---|---|
| 19 stream | window | 0 | 1 | 46 / 21 |
| 20 | tokens, budget 2000 | 2 | 1 | 79 / 90 |
| 22 | summary, window 0 | 0, plus a summary of 6 | 2 | summarising call 326 / 116, then the chat call 183 / 5 |
| 24 | springai, window 2 | 2 | 1 | 56 / 191 |

Two things that run showed:
- **A summary is not free.** On a conversation this short the summarising call (326 input tokens) cost more than sending the 6 messages would have. Summaries pay off on long conversations, where one call replaces many messages on every later turn.
- **A window forgets the evidence, not only the facts.** Request 22 answered "Asha" from the summary alone. Request 24 then sent only the last two messages ("What is my name?" and "Asha"), and Spring AI's eviction had deleted the rest and the summary. The model replied that it did not actually know the name and that "Asha" had been its mistake: it saw its own answer with nothing to support it.

In the journal, a streamed turn lists the calls up to the model; the save happens after the stream ends and is not listed in that entry's flow (request 20 proves it happened: it sent the 2 messages the stream stored).

## Three engines
The model call (`LlmChat`: engines, keys, retries, retired-model fallback) lives in `00-llm-engines`, so the engine switch works here too: `POST /engine` with `{"engine":"springai|plain|sdk"}`, `GET /engine` to read it. The same history reaches the model on all three, because this module builds the message list itself.

## Not here yet (honest list)
- `MessageChatMemoryAdvisor` and `ChatClient` are not used: Spring AI's memory is called directly (see concept 15). The advisor would do the same load and save, hidden inside the client.
- Spring AI's memory is shown with its window only. Its JDBC repository starter is not used; the adapter keeps one store for all strategies so they can be compared on the same conversation.
- A `springai` turn is read, then written whole (`replace`): two such turns on one conversation at the same moment can lose one of them. The same holds, more mildly, for the other strategies (both load, then both save, so neither sees the other's turn). Fine for one person chatting; a busy shared conversation needs a lock or a version check.
- The summary is not re-checked against the turns it replaces. A wrong or incomplete summary stays wrong until the conversation is deleted.
- The summarising call uses the same model and engine as the chat. A cheaper model for summaries is a common saving and is not built here.
- **Forgetting during a summary turn**: if `DELETE` runs while a `summary` turn of the same conversation is waiting for the model, that turn can save its summary afterwards. Once the new conversation grows past the covered count, the old summary would be used again. Closing this needs a version number stored with the summary; not built here.
- **Error text on the blocking endpoints** comes from the shared handler in `00-lab-guards`: a failed save is reported with fixed text, but a database error while LOADING history is returned with its (key-redacted, shortened) message, and the handler writes no log line of its own. Worth fixing in the shared library, for all modules.
- **Long streams**: no `spring.mvc.async.request-timeout` is set, so the server's default applies. A stream cut by it is not saved. The short answers this module asks for stay far below it.
- `estimatedTokens` is a character count divided by 4, not the provider's tokenizer, so the token budget is approximate.
- No retention rule deletes old conversations; only the explicit `DELETE` does (and the `springai` strategy, for what leaves its window).

## Run
Put `ANTHROPIC_API_KEY` in the git-ignored `.env`, start Postgres (`docker compose -f infra/docker-compose.yml up -d`), run `ChatMemoryApplication`, open `http://localhost:8084/`.
No Docker: set `MEMORY_STORE=memory` (history is then lost on restart).
