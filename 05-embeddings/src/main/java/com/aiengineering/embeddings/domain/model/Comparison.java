package com.aiengineering.embeddings.domain.model;

/** Two texts compared by meaning (three measures) and by shared words. */
public record Comparison(String a, String b, String model, int dimensions, double cosine, double dot, double euclidean, double keywordOverlap,
                         int inputTokens, int cacheHits) {}
