package com.aiengineering.embeddings.domain.model;

import java.util.List;

/** One vector size: what it costs to store and whether it still ranks the texts like the full size does. */
public record DimensionRow(int dimensions, int bytesPerVector, List<String> order, double topScore, boolean sameTopAsFull, boolean sameOrderAsFull,
                           int inputTokens, int cacheHits) {}
