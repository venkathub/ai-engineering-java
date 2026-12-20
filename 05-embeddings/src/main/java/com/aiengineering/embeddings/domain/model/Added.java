package com.aiengineering.embeddings.domain.model;

public record Added(String index, int added, int skippedDuplicates, int items, String model, int dimensions, int inputTokens, int cacheHits) {}
