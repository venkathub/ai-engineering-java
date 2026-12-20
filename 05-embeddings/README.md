# 05 - Embeddings

| Question | Answer |
|---|---|
| **What** | Turn a text into a vector (a fixed-length list of numbers) so that texts with similar meaning get vectors pointing in a similar direction. |
| **Why** | It makes "find by meaning" possible: the question "How do I get my money back?" finds "Our refund policy allows returns" without one shared word. RAG (module 06), duplicate detection and clustering are built on it. |
| **When** | Search, RAG, recommendations, deduplication, grouping. Not for deciding whether two texts agree (see the negation pitfall below). |
| **Where** | `EmbeddingService` (look at, compare, rank), `IndexService` (store and search), `CachedEmbedder` (do not pay again for a vector you still hold). The model is reached through the `Embedder` port; the adapter uses Spring AI's `EmbeddingModel`. |
| **Who** | Two moments: an indexing step embeds the texts once and stores the vectors; each query embeds only the question and compares. |
| **Which** | OpenAI `text-embedding-3-small` (1536 numbers, the default) or `text-embedding-3-large` (3072). Anthropic has no embeddings API. The model fixes the vector space: changing it means embedding everything again. |
| **How** | One request carries many texts and returns one vector each. Comparing two vectors is plain arithmetic (`VectorMath`, about 40 lines of Java). No chat model is used in this module. |

## Concepts to learn here
1. **A text becomes a vector**: `POST /vector` returns the dimensions, the vector's length (about 1), its storage size and the first 8 numbers. No single number means anything; only the direction of the whole list does. An embedding call has input tokens and no output tokens.
2. **Three measures** (`POST /compare`, and `POST /math` for vectors you type, free): **cosine** compares direction (1 same, 0 unrelated, -1 opposite); **dot** also counts length; **Euclidean** is a distance, so lower is closer. OpenAI's vectors have length 1, and for such vectors dot equals cosine and distance² = 2 - 2 × cosine, so all three always give the same order. They differ only for vectors that are not normalised: `{"a":[3,4],"b":[6,8]}` gives cosine 1, dot 50, distance 5.
3. **Scores are relative, not percentages**: measured, the money-back question and the refund sentence score cosine **0.33**; an unrelated sentence scores 0.04. 0.33 is the best match in that FAQ. Read a score next to the other scores of the same model, never alone.
4. **Meaning against keywords**: `POST /rank` embeds the question and all texts in one call and sorts the texts. Each result also carries `keywordOverlap` (shared words / all words) and `keywordRank`, the place it would have by shared words alone. Keywords still win for exact codes and names; real search often combines both (module 07).
5. **Batching** (`POST /batch`): one request can carry many texts. Batching saves round trips, not tokens. Measured with six texts: one request took 394 ms, six requests took 2487 ms, both 43 tokens and the same vectors.
6. **Caching** (`CachedEmbedder`): the same text with the same model and size always gives the same vector, so it is not paid for again while it stays in the cache. (It costs again after it is dropped at the 1000-entry limit, after `DELETE /cache`, or when two requests ask for the same new text at the same moment.) The key is model + size + text; leave the model out and a vector from one model would be handed back for another. Only the texts not seen before are sent, together, in one request. `GET /cache` shows hits and misses, `DELETE /cache` empties it.
7. **Shorter vectors** (`"dimensions": 256`, `POST /dimensions`): the `text-embedding-3` models can return fewer numbers. 256 numbers need 1024 bytes instead of 6144 and compare faster. Measured on the six FAQ texts: the refund text stayed first at 64, 256, 512 and 1536, but the order of the texts behind it changed at 64 and 256, and the top score rose as the vector shrank (0.45, 0.37, 0.35, 0.33). So a threshold chosen at one size does not carry over to another.
8. **A vector index by hand** (`/index/{name}`): `POST .../items` embeds the new texts once and stores text + vector; `POST .../search` embeds only the question and compares it with **every** stored vector (`scanned` in the answer). That brute-force scan is what a vector database replaces with an index structure (HNSW, IVF) once there are millions of vectors.
9. **One model per index**: the question must be embedded with the model and size the stored vectors were made with. An index remembers both, searches with them, and refuses texts embedded any other way (400). Vectors of two models are numbers in two unrelated spaces.
10. **Top-K always returns K**: ask the FAQ index "What is the capital of France?" and three texts come back, the best at 0.10. `"minScore": 0.25` turns that into no hits, which is the answer a RAG system needs to say "I don't know". The right value depends on the model and the data (here: true match 0.33, noise 0.10).
11. **Grid and groups** (`POST /groups`): every text against every text (`matrix`), and the groups a threshold makes. Measured at 0.5: two password questions (0.77) and two invoice questions (0.53) pair up, two other texts stay alone. Groups chain: if A is close to B and B to C, all three share a group even when A and C are not close.
12. **Where it goes wrong** (measured with `text-embedding-3-small`):
    | Pair | Cosine | What it shows |
    |---|---|---|
    | "The food was good" / "The food was not good" | 0.75 | negation barely moves the vector; it scored higher than "The meal was tasty" (0.74) |
    | "I love this product" / "I hate this product" | 0.66 | opposites are close: same topic |
    | "Where is the train station?" / "Wo ist der Bahnhof?" | 0.67 | the same meaning is close across languages |
    | "The bank raised its interest rates" / "We sat on the bank of the river" | 0.26 | a shared word with another meaning does not fool it |
    | "good" / "The food was good" | 0.39 | a very short text carries little meaning |
    | "invoice INV-2041" against invoices INV-2041 and INV-2014 | 0.78 / 0.70 | exact codes are told apart only narrowly: use keyword search for those |

## Follow one request in the API journal
The journal (`logs/api-journal-05-embeddings.log`, and the console) shows a ranking as one line per layer:
```
[embeddings/api]                      EmbeddingController.rank(RankRequest)
[embeddings/application]                EmbeddingService.rank(...)
[embeddings/application]                  CachedEmbedder.embed(List,EmbedOptions,boolean)     which texts are new?
[embeddings/infrastructure.springai]        SpringAiEmbedder.embed(List,EmbedOptions)         one request for all of them
[model/openai]                                Embedding model text-embedding-3-small   51 in tokens
[http]                                          via api.openai.com   HTTP 200
```
Send the same request again: the entry stops at `CachedEmbedder.embed`, and its header reads `0 model calls, 0 http calls`. That missing line is the cache.

What the other requests look like:
| Request | Lines to look for |
|---|---|
| `POST /batch` | `CachedEmbedder.embed` four times, each with a `SpringAiEmbedder.embed` under it: once with all texts (22 tokens for three), then once per text (9, 7, 6); header `4 model calls`. The cache is switched off for this request on purpose, so nothing is reused or kept |
| `POST /dimensions` | one `CachedEmbedder.embed` per size, each with its own model call unless cached |
| `POST /index/{name}/items` | `InMemoryVectorStore.info`, `list` (only for a new index: the limit check), `entries`, then `CachedEmbedder.embed`, then `InMemoryVectorStore.add` |
| `POST /index/{name}/search` | `InMemoryVectorStore.info`, `CachedEmbedder.embed` (the question only), `InMemoryVectorStore.entries`. The comparing itself is `NearestNeighbours`, a static rule, so it has no line |
| `POST /math`, `GET /cache`, `GET /index` | no model line at all |
| a refused request | `FAILED: IllegalArgumentException: ...` on the controller and service lines, then `ApiExceptionHandler.badInput` |

Rules (`VectorMath`, `KeywordOverlap`, `Groups`, `NearestNeighbours`, `Inputs`) are static methods and do not appear as journal lines; their time is part of the service line above them.

## Code structure (layered, ports and adapters)
```
com.aiengineering.embeddings
  EmbeddingsApplication
  api/              EmbeddingController, IndexController (the key, rate limit and error mapping come from `00-lab-guards`).
  application/      EmbeddingService (vector, compare, rank, batch, dimensions, groups, math), IndexService (add, search, show, delete),
                    CachedEmbedder (bounded cache, sends only the misses), EmbeddingDefaults (allowed models and limits).
  domain/
    model/          EmbedOptions, Embedded, Measure, Measures; VectorView, Comparison, Ranking, BatchReport, DimensionReport, Grouping, SearchResult...
    port/           Embedder (texts to vectors), VectorStore (named collections of text + vector).
    rule/           VectorMath, KeywordOverlap, NearestNeighbours, Groups, Inputs. Pure Java.
  infrastructure/
    springai/       SpringAiEmbedder (Spring AI's EmbeddingModel with per-request model and dimensions).
    memory/         InMemoryVectorStore.
```
Dependency rule: `api -> application -> domain <- infrastructure`, enforced by `ArchitectureTest`. The same test forbids provider SDKs, provider-specific Spring AI packages, chat models and raw HTTP clients in this module's classes: the provider is chosen in `application.yml`.

| Want to... | Touch only |
|---|---|
| Change a similarity measure or add one | `domain/rule/VectorMath`, `domain/model/Measure` |
| Allow another embedding model | `app.embeddings.models` in `application.yml` (name:dimensions) |
| Use another provider | the Spring AI starter in `pom.xml` and `spring.ai.model.embedding`; `SpringAiEmbedder` stays as it is |
| Keep vectors in a database | a new `VectorStore` adapter (module 06 uses pgvector through Spring AI instead) |
| Share the cache between instances | replace the map in `CachedEmbedder` with a shared store |
| Change limits | `domain/rule/Inputs`, and `app.embeddings.*` in `application.yml` |
| Test without a key | `FakeEmbedder` in the tests: words of one topic share an axis |

## Endpoints
| Endpoint | Cost | What it does |
|---|---|---|
| `POST /vector` | 1 embedding call, none when cached | body `{text, model, dimensions, cache}`; only `text` is required |
| `POST /compare` | 1 call for both texts | body `{a, b, model, dimensions}`; three measures and keyword overlap |
| `POST /rank` | 1 call for the texts not cached | body `{query, texts, measure, model, dimensions}`; 1 to 50 texts |
| `POST /groups` | 1 call | body `{texts, threshold, model}`; grid, groups, pairs, closest pair |
| `POST /batch` | 1 call + 1 per text, cache off | body `{texts, model}`; 2 to 20 texts, paid for twice on purpose |
| `POST /dimensions` | 1 call per size | body `{query, texts, sizes, model}`; 2 to 20 texts, at most 4 sizes, the full size is added |
| `POST /index/{name}/items` | 1 call for the new texts | body `{texts, model, dimensions}`; model and size only matter for a new index |
| `POST /index/{name}/search` | 1 call for the question | body `{query, topK, minScore}`; top 3 and no minimum by default |
| `GET /index/{name}`, `GET /index`, `DELETE /index/{name}` | free | show, list, delete. An unknown name is an empty index, not an error |
| `POST /math` | free | body `{a, b}`: two vectors of numbers |
| `GET /cache`, `DELETE /cache` | free | cache figures; empty the cache |
| `GET /settings` | free | allowed models with their sizes, measures, limits |

Paid answers carry `inputTokens` (what was really sent to the model) and `cacheHits` (texts answered without it).

## Production guards
Same as modules 01 to 04, from the shared library `00-lab-guards`: optional `X-Lab-Key`, 120 requests per minute per client, 400 for bad input, 502 masked, key-like text redacted. When a key is set, every API path is guarded, including the free reads of an index (it holds texts people added) and of the cache. Open without the key: `GET /settings` (so the page can fill its model list), the page and its static files, `/trace/{id}` and `/actuator` (health, info, metrics, prometheus). **Index names have no dot**, so a name can never look like a file. The review of this module found that the shared filter let any path ending in `.html`, `.js`, `.css` or `.ico` through as a static file, which made an index named `notes.js` readable and deletable without the key; a path with a `;` parameter (`/cache;.js`) got through the same way. The filter was fixed for all modules (a suffix now opens only a GET or HEAD directly under the root or a kit folder, and a URL with `;` is always guarded); the name rule stays as a second lock. `SecurityPolicyTest` pins both forms as 401. Limits: text up to 2000 characters, lists up to 50 texts (20 for `/batch` and `/dimensions`, which call the model several times), 20 indexes of 500 texts, 1000 cached vectors (least recently used dropped). The most one request can cost is `/batch` with 20 long texts (21 model calls) or `/dimensions` with 21 texts at 5 sizes (5 calls); with the default empty key anyone who can reach the port can send 120 such requests a minute, so set `LAB_API_KEY` anywhere but your own machine. The most the indexes can hold is 20 x 500 vectors, roughly 120 MB of numbers at 3072 dimensions (plus the texts and the cache): give the JVM enough heap for that, or lower `app.embeddings.max-indexes`. What the model returns is checked before it is used or cached: one vector per text, each of the size asked for. Only models listed in `app.embeddings.models` are accepted: the caller's request must not choose what the server pays for. Texts travel in JSON bodies, never in the URL. The page shows every text with `textContent`.

## Tests (`./mvnw -pl 05-embeddings -am verify`, no API key needed)
93 tests: `EmbeddingDefaultsTest` (a wrong setting stops start-up and names its property), `RulesTest` (the three measures on numbers you can check by hand, keyword overlap, nearest neighbours, grouping, limits), `EmbeddingServiceTest`, `CachedEmbedderTest` and `IndexServiceTest` (every use case through the real services, cache and store with a fake embedder), `SpringAiEmbedderTest` (what the adapter asks Spring AI for and how it reads the answer), `ApiContractTest` (every endpoint through Spring MVC, 400s, a masked 502), `SecurityPolicyTest` (what the access key guards), `PageWiringTest` (the page's ids, routes and request bodies match the controllers), `ArchitectureTest`.
The fake embedder is a toy: it proves the plumbing (order, caching, counting, errors), not that real embeddings capture meaning. The live check does that.

Live check: `python3 tools/bruno_check.py bruno/05-embeddings` (32 requests). Run on 2026-12-20 against OpenAI, before and again after the review fixes: 143 of 143 assertions passed, with 16 model calls and 285 input tokens in total (a fraction of a cent; check OpenAI's current price list). The lab page was clicked through in a browser on every tab with real embeddings. All numbers in this README come from single runs on that day: read them as examples, not benchmarks. Scores can shift slightly between runs and will differ with another model.

## Not here yet (honest list)
- **One provider.** Only OpenAI is wired. A local model (Spring AI's ONNX transformers starter, Ollama) would make the module free to run and would show "different model, different space" across providers; it is not built.
- **Brute-force search only.** No approximate index (HNSW, IVF), no metadata filters, no persistence: the indexes and the cache are maps in this JVM, gone on restart and not shared between instances. Module 06 uses pgvector.
- **No chunking.** A text is embedded whole, up to 2000 characters. Long documents need splitting first (modules 06 and 07).
- **No per-user separation of indexes.** Anyone who may call the app can read, extend and delete every index.
- **Concurrent adds are read-then-write.** Two callers adding the same new text at the same moment both embed it (the store still keeps it once), and both could pass the size limit check. Two callers creating indexes at the same moment can pass the limit of 20. Two callers creating the same new index with different models both pay for their embeddings; the second is then refused with a 400.
- **A provider that reports no token usage** shows as `inputTokens: 0` in the answer, the same as a cached text; only a warning in the log tells them apart.
- **Grouping is the simplest kind** (connected by threshold). It chains, and it compares every pair, so it is for tens of texts, not thousands.
- **Keyword overlap is a plain word-set ratio**, not BM25: it ignores word frequency and word forms ("refund" and "refunds" are different words to it).
- **The measured length of the vectors is about 1, not exactly 1** (for example 1.0003), so dot and cosine agree to about three decimals, not perfectly.
- **The page's trace panel counts chat tokens only.** For an embedding call its "Tokens in / out" tile reads 0 / 0 while "Model calls" says 1 embedding; the real token count is in the answer (`inputTokens`) and in the journal line. The panel is shared code (`00-trace-logging` / `00-lab-guards`) and was left as it is.
- **Retries** on rate limits are whatever Spring AI's OpenAI client does by default; this module adds none and does not test them.
- **Error text** for an unexpected failure comes from the shared handler in `00-lab-guards` (key-redacted, shortened), which writes no log line of its own; the journal entry is the record.

## Run
Put `OPENAI_API_KEY` in the git-ignored `.env`, run `EmbeddingsApplication`, open `http://localhost:8085/`. No database and no Anthropic key are needed.
