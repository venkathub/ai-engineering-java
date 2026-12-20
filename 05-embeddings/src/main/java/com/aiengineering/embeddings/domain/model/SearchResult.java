package com.aiengineering.embeddings.domain.model;

import java.util.List;

/** {@code scanned} is how many stored vectors were compared with the query: all of them. That is what a vector database's index avoids. */
public record SearchResult(String index, String query, int topK, double minScore, int scanned, List<Hit> hits, int inputTokens, int cacheHits) {}
