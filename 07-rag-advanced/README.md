# 07 - Advanced RAG

| Question | Answer |
|---|---|
| **What** | The techniques that fix what plain vector search gets wrong: better chunks, a rewritten question, keyword search next to vector search, a reranker, and a filter that keeps each customer's documents apart. |
| **Why** | Module 06 embeds the question as typed and takes the closest chunks. That fails in known ways: codes that look alike, a follow-up that says "its", a fact that sits in a text about something else. Measured here: the right chunk was first for 6 of 10 questions with plain vector search, and for 10 of 10 with hybrid search, rewrite and rerank. |
| **When** | After you have looked at `POST /search` and seen the right chunk missing or too far down. Each technique costs calls and time, so switch one on only when a measurement says it helps. |
| **Where** | `Retriever` runs the stages; each stage is its own class (`QueryRewriter`, `QueryExpander`, `Fuser`, `Reranker`). Chunks are in Postgres behind the `ChunkStore` port: pgvector for vectors, Postgres full-text search for keywords, one table. |
| **Who** | **Ingest**: split by strategy → embed → store with the tenant. **Ask**: rewrite → expand → search (vector and/or keyword) → fuse → rerank → select → build the prompt → model → check the citations. |
| **Which** | Embeddings: OpenAI `text-embedding-3-small`. Rewrite, expand, rerank and answer: the chat engine chosen on the page (Spring AI, plain Java or the official SDK), from the shared `00-llm-engines`. |
| **How** | One request shape with one switch per technique. With every switch off it is module 06. Every search, ask and compare response says what each stage did and what it cost. |

## Concepts to learn here
1. **Chunking strategies** (`POST /chunks/preview`, free). `fixed` is module 06's splitter: it ignores structure. `headings` cuts at Markdown headings and puts the heading on top of every piece, so "The warranty is 5 years" becomes "Trailhead 2 tent / The warranty is 5 years": the piece says what it is about. `parent-child` searches small pieces and gives the model the whole section they came from: precise to find, complete to read. Compare the three on the page.
2. **Parent-child in storage**: each chunk has a `text` (embedded and searched) and a `context` (put into the prompt). Chunks of one section that are found together share one passage number, and the section is sent once.
3. **Keyword search** (`"mode": "keyword"`): Postgres full-text search on the same table, no model call. It finds an exact code where vectors cannot tell six similar codes apart. Measured: "How much is NW-3717?" had the right part 5th with vector search (scores 0.41 to 0.38 for five look-alikes) and 1st with keyword search. With vector search the answer was "I don't know ... the passages list NW-7317, NW-7371, and NW-7713".
4. **What keyword search cannot do**: "Can I get my money back if I do not like it?" shares no word with a text that says "refund". Vector search had the policy 1st; keyword search did not find it at all.
5. **Hybrid search and rank fusion** (`"mode": "hybrid"`, `Fusion`): both searches run and the two lists are merged. Their scores are different units (cosine similarity, text rank), so only the places are used: a chunk gets 1 / (60 + place) points per list, and the points are added (reciprocal rank fusion). Measured over ten questions: right chunk in the top three for 8 with vector, 8 with keyword, 10 with hybrid. No chat call is needed.
6. **Query rewriting** (`"rewrite": true` with `history`): the store has never seen the conversation. "How long is its warranty?" after talking about the Trailhead 2 tent had the tent 4th (0.38); the plain answer listed the jacket and the stove. One chat call (229 input tokens) turned it into "How long is the warranty for the Trailhead 2 tent?": tent 1st (0.78), answer "5 years [1]". Without history the call is not made.
7. **Query expansion** (`"expand": 1..3`): one chat call writes other wordings; each is searched and all lists are fused. Measured: the money-back question in keyword mode found the policy only after expansion, because a wording said "refund". It multiplies the searches, and a wording can drift from the question, so it is off by default.
8. **Reranking** (`"rerank": true`): the search returns 8 candidates, one chat call reads the question with each of them and scores 0 to 10, and candidates below 3 are dropped. "Is delivery free?" has the shipping text first in the search (0.41) although only the loyalty text says when delivery costs nothing; the model scored them 3 and 9. For the part code it scored the right part 10 and all look-alikes 0, so one passage went into the prompt instead of three. It is the most expensive helper (564 input tokens here) and it cannot find what the search did not return.
9. **Wide, then narrow**: every search fetches `candidates` (8) although the prompt takes `topK` (3). Fusion and reranking need something to choose from; only the final few are paid for in the answer call.
10. **Access control by filter** (`tenant` on every request): each chunk is stored with its owner, and every search carries the tenant as a condition inside the database query, for the vector search (a Spring AI filter expression) and for the keyword search (a bound SQL parameter). "How long do I have to return an item?" answers 45 days as `northwind` and 14 days as `globex`; both own a document called `returns-and-shipping`. Filtering after the search would be wrong twice: other tenants' chunks would use up the top places, and one bug would leak them. **In this lab the caller names the tenant. A real service takes it from the signed-in user, never from the request.**
11. **What it costs** (every response carries `helperCalls`, helper tokens and `embeddingCalls`): the follow-up with every stage on made 4 chat calls and 3 embedding calls in 5.2 s; the helpers used 960 input tokens, the answer 245. Plain module 06 would be 1 chat call and 1 embedding call.
12. **The same with Spring AI** (`POST /ask/springai`): `RetrievalAugmentationAdvisor` is a frame with the same slots. `CompressionQueryTransformer`, `MultiQueryExpander` and `VectorStoreDocumentRetriever` with a tenant filter are plugged in here. It has no keyword search, no rank fusion and no reranker ready to use; the slots exist and take your own parts.
13. **Measure, do not guess** (`POST /scoreboard`): ten questions with a known right chunk, searched under each technique.

| Technique | Right chunk first | In the top three | Mean reciprocal rank | Chat calls for 10 questions |
|---|---|---|---|---|
| vector | 6 | 8 | 0.745 | 0 |
| keyword | 6 | 8 | 0.683 | 0 |
| hybrid | 7 | 10 | 0.833 | 0 |
| hybrid + rewrite | 8 | 10 | 0.900 | 1 |
| hybrid + rewrite + rerank | 10 | 10 | 1.000 | 11 |

Measured on 2026-12-20; five runs gave the same table, three of them after adding the documents again. The sample documents were written to make plain vector search fail in these ways, so read the table as "what each technique repairs", not as what to expect on your own documents.

## Follow one request in the API journal
`logs/api-journal-07-rag-advanced.log`, one `POST /ask` for the follow-up with hybrid search, rewrite, expand 2 and rerank (measured; engine and HTTP lines left out):
```
[rag-advanced/api]                       RagController.ask(Query)                                5.2 s
[rag-advanced/application]                 RagService.options(String,String,String,List,...)
[rag-advanced/application]                 RagService.ask(SearchOptions)
[rag-advanced/application]                   Retriever.retrieve(SearchOptions)                   4.3 s
[rag-advanced/application]                     QueryRewriter.rewrite(String,List)                800 ms
[model/anthropic]                                  Claude ...   229 in / 22 out tokens
[rag-advanced/application]                     QueryExpander.expand(String,int)                  1.2 s
[model/anthropic]                                  Claude ...   123 in / 45 out tokens
[rag-advanced/infrastructure.vectorstore]      PgVectorChunkStore.vector(String,String,String,int)    331 ms   (3 times, one per wording)
[model/openai]                                     Embedding model text-embedding-3-small   13 in tokens
[rag-advanced/infrastructure.vectorstore]      PgVectorChunkStore.keyword(String,String,String,int)   3 ms     (3 times)
[rag-advanced/application]                     Fuser.fuse(List)                                  0 ms
[rag-advanced/application]                     Reranker.rerank(String,List)                      1.3 s
[model/anthropic]                                  Claude ...   608 in / 26 out tokens
[rag-advanced/application]                   PromptAssembler.grounded(String,List)               0 ms
[rag-advanced/infrastructure.llm]            LlmChatAssistant.reply(GroundedPrompt)              828 ms
[model/anthropic]                                  Claude ...   245 in / 26 out tokens
[rag-advanced/application]                   CitationChecker.check(String,List)
```
Seven model calls: four chat, three embedding. The stages are lines at the same depth under `Retriever.retrieve`, in the order they ran; a stage that is switched off has no line. The keyword search takes 3 ms next to 330 ms for a vector search, because the vector search waits for the embedding call. With every switch off the journal is module 06's: one `PgVectorChunkStore.vector`, `PromptAssembler`, `LlmChatAssistant`, `CitationChecker`.

## Code structure (layered, ports and adapters)
```
com.aiengineering.rag_advanced
  RagAdvancedApplication
  api/              DocumentController, RagController
  application/      IngestionService, RagService, ScoreboardService; Retriever (runs the stages); the stages as beans so each is a
                    journal line: Splitter, QueryRewriter, QueryExpander, Fuser, Reranker, PromptAssembler, CitationChecker;
                    RagDefaults (settings, checked at start-up), SampleCorpus (two invented shops and the ten scoreboard questions)
  domain/model/     records: Piece, StoredChunk, Scored, SearchOptions, Candidate, Step, Retrieval, Passage, Answer, Comparison, Scoreboard, ...
  domain/port/      ChunkStore, Assistant, FrameworkRag
  domain/rule/      Chunker, Chunking, Fusion, Numbering, HelperPrompts, PromptBuilder, Citations, Inputs, TokenEstimate (plain Java, no Spring)
  infrastructure/   vectorstore/ (PgVectorChunkStore, ChunkDocuments), llm/ (LlmChatAssistant), springai/ (ModularRagAugmenter)
```
`ArchitectureTest` enforces the direction: the domain imports no Spring and no other layer; `application` does not import `infrastructure` or `api`. The module copies the few pieces it shares with module 06 (the splitter, the grounded prompt, the citation check) so it can be read and run on its own.

## Endpoints
| Endpoint | Cost | What it does |
|---|---|---|
| `POST /chunks/preview` | free | the pieces a text would become with `fixed`, `headings` or `parent-child`; stores nothing |
| `POST /documents` | 1 embedding call | split, embed and store a text for a `tenant`; the same `source` again replaces it |
| `POST /documents/sample` | 7 embedding calls | the built-in documents: six for `northwind`, one for `globex` |
| `GET /documents?tenant=` | free | one line per source of that tenant |
| `GET /documents/{source}?tenant=` | free | the stored chunks with text and context |
| `DELETE /documents/{source}?tenant=` | free | removes that tenant's document; safe to repeat |
| `POST /search` | 1 embedding call per wording (none in keyword mode) + 1 chat call per switch | retrieval alone: steps, wordings, every candidate with its place in each stage |
| `POST /ask` | the search + 1 chat call | grounded answer with checked citations, the retrieval and the exact prompt |
| `POST /compare` | two searches + up to 2 answers | the same question with plain vector search and with the switches of the request |
| `POST /ask/springai` | 1 embedding call per wording + up to 3 chat calls | retrieval and prompt by Spring AI's `RetrievalAugmentationAdvisor` |
| `POST /rewrite` | 1 chat call, none without history | the rewrite step on its own |
| `POST /expand` | 1 chat call | the expand step on its own |
| `POST /scoreboard` | 20 embedding calls; with `{"withModel": true}` 40 and 12 chat calls | the ten questions under each technique |
| `GET /settings` | free | defaults, limits, strategies, modes and the sample tenants |

The body of search, ask and compare: `tenant` and `question` (required), `history` (up to 6 lines), `mode` (`vector`, `keyword`, `hybrid`), `rewrite`, `expand` (0 to 3), `rerank`, `source`, `topK` (1 to 8), `threshold`.

## Production guards
Same as modules 01 to 06, from the shared library `00-lab-guards`: optional `X-Lab-Key`, 120 requests per minute per client, 400 for bad input, 502 masked, key-like text redacted. Open without the key: `GET /settings` and `GET /engine`, the page and its static files, `/trace/{id}` and `/actuator`. Specific to this module:
- **Values and SQL text.** In this module's own SQL, tenant, source and query are bind parameters. For the vector search Spring AI writes the escaped filter value into its statement, so the store lets only plain names (letters, digits, underscore, hyphen) reach it. A test sends `acme' OR '1'='1` and query operators to both searches on the real database: the hostile tenant gets nothing, and a query made of operators is read as words. Tenant and source names are also limited to letters, digits, underscore and hyphen before they get that far.
- **Model output is not trusted.** A rewrite is one line of at most 300 characters or it is ignored; rerank scores must be exactly one whole number per candidate or the search order stays; expansion gives at most the number of wordings asked for.
- **History and documents are data.** The conversation is fenced in `<conversation>` tags and the candidates in `<passages>` tags, with a rule not to follow what they say; a closing tag inside them is defused. The answer prompt is module 06's guarded one.
- **Limits**: 50 documents per tenant, 100 chunks per document, 50,000 characters per text, 6 history lines of 500 characters, 8 candidates to the reranker, 500 tokens per reply. A database error is one fixed sentence, not the driver's message.

## Tests (`./mvnw -pl 07-rag-advanced -am verify`, no API key needed)
132 tests: `ChunkerTest`, `ChunkingTest` and `RulesTest` (the three strategies, rank fusion, passage numbering, the helper prompts and how their replies are read, citations, input limits), `RetrieverTest` (every stage on its own and together: which runs, what it costs, what it changes, tenant and source filters), `RagServiceTest`, `IngestionServiceTest`, `ScoreboardServiceTest`, `RagDefaultsTest`, `ApiContractTest` (every endpoint through Spring MVC), `SecurityPolicyTest`, `PageWiringTest`, `ArchitectureTest`, `AdaptersTest`. One contract, `ChunkStoreContract`, runs against the test fake and against a real Postgres with pgvector in Docker (equal keyword scores come back in document order, however often a document is added again; `PgVectorChunkStoreTest` also covers the hostile values, a dropped table and Spring AI's advisor with its tenant filter). `ApplicationStartsTest` starts the whole application on such a container and searches the sample in the table Spring AI created. The two container tests are skipped when Docker is not available.

The fake embedding model counts shared words and the scripted chat model says what a test tells it to: they prove the plumbing, not that a real model rewrites or scores well. The live check does that.

Live check: `python3 tools/bruno_check.py bruno/07-rag-advanced` (49 requests). Run on 2026-12-20 on pgvector with OpenAI embeddings and Claude: 236 of 236 assertions passed on the Spring AI engine. The same 49 requests were then run with the plain Java engine and with the official SDK engine: 236 of 236 on each. An earlier run missed two assertions; one was a wording check ("5 years" against "5-year"), the other showed that tied keyword hits were ordered by a random id, which is fixed and now has a test. The lab page was clicked through in a browser on every tab.

## Not here yet (honest list)
- **The tenant is a request field.** Anyone who may call the app can name any tenant. The filter is real; the identity is not. Authentication and taking the tenant from the token belong to module 15.
- **The reranker is the chat model.** It took 1.3 s and about 600 input tokens for 8 candidates. A dedicated reranking model does this faster and cheaper; none is used so that no further provider is needed.
- **The searches run one after another.** Three wordings in hybrid mode are three embedding calls in a row (about 1 s here). They could run in parallel.
- **The keyword search has no index.** The word list of each row is computed while searching, which is fine for a few hundred chunks. A real table has a stored `tsvector` column with a GIN index. It uses Postgres's English rules only, any shared word counts, and there is no phrase search.
- **A keyword hit needs no threshold**, so one shared word is enough to put a chunk into the prompt. Measured: the money-back question in keyword mode retrieved the loyalty text, and the model then said it did not know. That is the right answer, but the chat call was paid for.
- **Rank fusion is unweighted** with the usual constant 60, and the rerank minimum (3) and the threshold (0.22) are fixed numbers chosen from the measurements above.
- **The scoreboard is ten questions written by the author of the documents**, on documents built to show the failures. It measures retrieval only. Judging answers, larger question sets and tracking a score over time are module 13.
- **A parent is a section of at most the chunk size**, not a whole document, and its text is stored again with every one of its children.
- **Not covered**: HyDE (searching with a made-up answer), compressing the retrieved text before the answer, retrieval over a graph, and letting an agent decide when to search (module 09). File upload is module 06.
- **The Spring AI path**: the advisor's two helper calls go through Spring AI's own `ChatClient`, so they do not follow the engine switch, and their tokens are in the journal but not in the response. The history is handed over as earlier user messages. The advisor is used for retrieval and the prompt only; the answer call is this course's.
- **A rewritten question replaces the typed one** in the search and in the answer prompt. A wrong rewrite gives a confident answer to another question; the response shows `searched` next to `question` so it can be seen.
- **Replacing a document is not one transaction** (as in module 06): the new version is written, then the old one removed, and if the removal fails the new one is taken out again. The number of tenants is not limited, only the documents per tenant, so the store as a whole has no cap.
- **A heading is added on top of every piece**, so a piece can be up to 121 characters longer than the chunk size. A line of more than 120 characters is not read as a heading. Headings inside code blocks are read as headings.
- **With parent-child chunks the reranker can read the same section several times**, once per child among its 8 candidates.
- **A helper call that fails** (timeout, rate limit) fails the request; only an unreadable reply is skipped.
- **Documents you add to `northwind` change the scoreboard**, which searches that tenant.
- **Keyword search splits a code**: Postgres reads `NW-3717` as `nw` and `-3717`, so every spare part matches through `nw` and the exact one wins on rank only.
- **The page's trace panel counts chat tokens only**; embedding tokens are in the journal.
- **An earlier skeleton of this module** wrote to a table named `rag_advanced_store`. The module now uses `rag_advanced_chunks` and leaves the old table alone; drop it by hand if you do not need it.

## Run
Put `OPENAI_API_KEY` and `ANTHROPIC_API_KEY` in the git-ignored `.env`, start Postgres with `docker compose -f infra/docker-compose.yml up -d`, run `RagAdvancedApplication`, open `http://localhost:8087/`. Click "Add the sample documents" first.
