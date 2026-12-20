package com.aiengineering.embeddings.domain.model;

import java.util.List;

/**
 * Texts compared with each other and grouped by a similarity threshold. {@code matrix[i][j]} is the cosine similarity of text i and text j
 * (the diagonal is each text with itself). {@code pairs} are the pairs at or above the threshold; {@code closest} is the closest pair of
 * all, to help pick a threshold.
 */
public record Grouping(double threshold, String model, List<String> texts, List<List<Double>> matrix, List<List<String>> groups, List<Pair> pairs,
                       Pair closest, int inputTokens, int cacheHits) {}
