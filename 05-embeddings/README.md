# 05 - Embeddings

| Question | Answer |
|---|---|
| **What** | Convert text into a vector (list of numbers) where similar meaning = nearby vectors. |
| **Why** | Enables semantic search: find "refund policy" when the user typed "get my money back". |
| **When** | Building search, RAG, recommendations, deduplication, clustering. |
| **Where** | `EmbeddingModel` -> provider (OpenAI here; Anthropic has no embeddings API). |
| **Who** | Indexing job (writes vectors) and query service (reads vectors). |
| **Which** | Model choice fixes the vector size (1536 for text-embedding-3-small). Changing it means re-indexing everything. |
| **How** | `embeddingModel.embed(text)` -> `float[]`; compare with cosine similarity. |

Files: `EmbeddingExplorer`, `SimilarityMath`.
