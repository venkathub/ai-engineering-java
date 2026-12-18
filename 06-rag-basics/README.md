# 06 - RAG Basics (Retrieval-Augmented Generation)

| Question | Answer |
|---|---|
| **What** | Look up relevant document chunks first, then let the LLM answer using them. |
| **Why** | LLMs don't know your private/current data and may hallucinate. RAG grounds answers in your sources. |
| **When** | Q&A over company docs, policies, manuals, tickets. |
| **Where** | Ingestion pipeline (offline) + query pipeline (online) + pgvector store. |
| **Who** | Data owners supply docs; platform runs ingestion; users ask questions. Enforce document-level access control! |
| **Which** | Choices: chunk size/overlap, embedding model, top-k, similarity threshold. |
| **How** | read -> split -> embed -> store (ingest); embed question -> search -> stuff into prompt -> answer (query). |

Needs pgvector: `docker compose -f infra/docker-compose.yml up -d`.
Files: `DocumentIngestionService`, `RagQueryService`, `RagController`.
