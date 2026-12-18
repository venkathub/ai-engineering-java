# 07 - Advanced RAG

| Question | Answer |
|---|---|
| **What** | Techniques that raise RAG accuracy beyond "embed + top-k". |
| **Why** | Naive RAG fails on vague questions, multi-part questions, and large corpora. |
| **When** | After module 13 (evaluation) shows retrieval is your bottleneck. Measure first, then optimize. |
| **Where** | Pre-retrieval (query rewrite/expansion), retrieval (hybrid, metadata filters), post-retrieval (rerank, compress). |
| **Who** | AI engineer + domain expert who can judge answer quality. |
| **Which** | Query rewriting, multi-query, hybrid (keyword+vector), metadata filtering, reranking, parent-child chunks. |
| **How** | Spring AI modular RAG: `RetrievalAugmentationAdvisor` with pluggable transformers/retrievers/augmenters. |

Needs pgvector. Files: `ChunkingPolicy` (YOUR decision - see TODO), `QueryTransformPipeline`, `RerankingService`, `AccessControlledRetriever`.
