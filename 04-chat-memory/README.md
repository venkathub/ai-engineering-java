# 04 - Chat Memory

| Question | Answer |
|---|---|
| **What** | Give a stateless LLM a "memory" of the conversation. |
| **Why** | LLM APIs forget everything between calls. The model knows only what THIS request carries, so your code must send the history again. |
| **When** | Any multi-turn chat. Trim once history costs too much or nears the context window. |
| **Where** | `ChatService` runs the turn; `ConversationStore` keeps the history (Postgres by default); `HistoryTrimmer` chooses what is sent. |
| **Who** | A conversation belongs to a user: the storage key is user + conversation id, so users cannot read each other's chats. |
| **Which** | Trimming by sliding window (the last N messages). Token budget and summarising come next (see "Not here yet"). |
| **How** | Load the stored turns, trim, call the model with system prompt + kept turns + new message, then save the question and the answer together. |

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
10. **Forgetting**: `DELETE /conversations/{id}` removes the history. Safe to repeat.

## Follow one turn in the API journal
The journal (`logs/api-journal-04-chat-memory.log`, and the console) shows the four steps of a turn as four lines under `ChatService.send`:
```
[chat-memory/api]                    ConversationController.send(...)
[chat-memory/application]              ChatService.send(...)
[chat-memory/infrastructure.jdbc]        JdbcConversationStore.history(ConversationKey)     1. load
[chat-memory/application]                SlidingWindowTrimmer.select(List,int)              2. trim
[chat-memory/infrastructure.llm]         LlmChatAssistant.reply(String,List)                3. call (the model lines follow, with tokens)
[chat-memory/infrastructure.jdbc]        JdbcConversationStore.append(ConversationKey,List) 4. save
```
With `"memory": false` lines 1, 2 and 4 are missing. On a preview, lines 3 and 4 are missing. The prompt section of the entry shows the message list the model received.

## Code structure (layered, ports and adapters)
```
com.aiengineering.chat_memory
  ChatMemoryApplication
  api/              ConversationController (the key, rate limit and error mapping come from `00-lab-guards`).
  application/      ChatService (the turn: load, trim, call, save), SlidingWindowTrimmer.
  domain/
    model/          Turn, Role, ConversationKey; SendResult, Outgoing, History, Selection, Reply, Usage...
    port/           ConversationStore, HistoryTrimmer, Assistant.
    rule/           SlidingWindow, TokenEstimate, Inputs. Pure Java.
  infrastructure/
    jdbc/           JdbcConversationStore (the table and its SQL, in one class).
    memory/         InMemoryConversationStore.
    llm/            LlmChatAssistant (turns to the message list of `LlmChat`, from `00-llm-engines`).
```
Dependency rule: `api -> application -> domain <- infrastructure`, enforced by `ArchitectureTest`.

| Want to... | Touch only |
|---|---|
| Change how history is trimmed | `domain/rule/SlidingWindow`, or a new `HistoryTrimmer` |
| Keep history somewhere else (Redis, a file) | a new `ConversationStore` adapter; run `ConversationStoreContract` against it |
| Change the system prompt or default window | `app.memory.system`, `app.memory.window` in `application.yml` |
| Fix a model call, a timeout or a retry | `00-llm-engines`, not this module |
| Test a turn without a model or a database | `ChatServiceTest` (scripted `Assistant`, in-memory store) |

## Endpoints
| Endpoint | Cost | What it does |
|---|---|---|
| `POST /conversations/{id}/messages` | 1 call | one turn. Body `{message, memory, window}`; `memory` (default true) and `window` are optional |
| `POST /conversations/{id}/preview` | free | same body; the message list that would be sent, with a token estimate |
| `GET /conversations/{id}/messages` | free | everything stored, oldest first |
| `DELETE /conversations/{id}` | free | forget the conversation |
| `GET /conversations` | free | the caller's conversations and their sizes |
| `GET /memory` | free | store kind, default window, limits, system prompt |

All take the optional `X-User-Id` header (missing means the shared user `anonymous`). A send returns `{conversationId, user, answer, memory, historySent, historyDropped, storedMessages, window, estimatedTokens, usage, finishReason, store}`. Bad input is 400 (message 1 to 4000 characters, window 0 to 100, ids of letters, digits, `.`, `_`, `-`, 1 to 64); an upstream failure is 502 with a masked message; an unknown conversation is an empty history, not a 404.

## Production guards
Same as modules 01 to 03, from the shared library `00-lab-guards`: optional `X-Lab-Key`, 120 requests per minute per client, 400 for bad input, 502 masked, key-like text redacted. Every conversation path is guarded, reads included: stored chats are private even when reading them costs no tokens. SQL values are bind parameters, never part of the SQL text.

## Tests (`./mvnw -pl 04-chat-memory -am verify`, no API key and no Docker needed)
67 tests: `RulesTest` (window, estimate, limits, key), `ChatServiceTest` (the turn, isolation, trimming, preview, failures, with a scripted model), `ConversationStoreContract` run by both `InMemoryConversationStoreTest` and `JdbcConversationStoreTest` (real SQL on H2 in PostgreSQL mode, including the all-or-nothing append), `LlmChatAssistantTest`, `ApiContractTest` (every endpoint through MockMvc), `SecurityPolicyTest`, `ArchitectureTest`.
Checked by hand on real Postgres 17: the table and index are created, and history, preview, list and delete return seeded rows correctly.
Live check: `python3 tools/bruno_check.py bruno/04-chat-memory --port 8084` (14 requests; 3 of them call the model). Run on Sonnet 5.5 with the Postgres store and the Spring AI engine: 55 of 55 assertions passed.

## Three engines
The model call (`LlmChat`: engines, keys, retries, retired-model fallback) lives in `00-llm-engines`, so the engine switch works here too: `POST /engine` with `{"engine":"springai|plain|sdk"}`, `GET /engine` to read it. The same history reaches the model on all three, because this module builds the message list itself.

## Not here yet (honest list)
- **Token-budget trimming and summarising old turns**: only the sliding window exists. A window forgets whatever falls out of it, however important.
- **Streaming with memory** (save only when the stream ends cleanly).
- **Spring AI's own memory** (`ChatMemory`, `MessageChatMemoryAdvisor`) side by side with this hand-built one. Note the difference to come: Spring AI's `MessageWindowChatMemory` evicts on save; this module keeps everything and trims on send.
- **The page** is still the generated request list (no user field, so `X-User-Id` needs Bruno or curl); the lab page with tabs and the engine picker comes with the items above.
- Two requests to the same conversation at the same moment do not see each other's turn (both load, then both save). Fine for one person chatting; a busy shared conversation needs a lock or a version check.
- `estimatedTokens` is a character count divided by 4, not the provider's tokenizer.
- No retention rule deletes old conversations; only the explicit `DELETE` does.

## Run
Put `ANTHROPIC_API_KEY` in the git-ignored `.env`, start Postgres (`docker compose -f infra/docker-compose.yml up -d`), run `ChatMemoryApplication`, open `http://localhost:8084/`.
No Docker: set `MEMORY_STORE=memory` (history is then lost on restart).
