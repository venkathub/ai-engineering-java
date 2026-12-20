/**
 * Use cases: {@code EmbeddingService} (look at, compare and rank vectors), {@code IndexService} (store and search them) and
 * {@code CachedEmbedder} (never pay twice for the same text). No web and no Spring AI types here: the model is reached through the
 * {@code Embedder} port.
 */
package com.aiengineering.embeddings.application;
