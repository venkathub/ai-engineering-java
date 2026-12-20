package com.aiengineering.embeddings.domain.model;

import java.util.List;

public record Ranking(String query, String model, int dimensions, String measure, List<Ranked> results, int inputTokens, int providerCalls, int cacheHits) {}
