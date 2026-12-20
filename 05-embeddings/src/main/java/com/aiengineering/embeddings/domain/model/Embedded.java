package com.aiengineering.embeddings.domain.model;

import java.util.List;

/**
 * What one embedding request gave back: one vector per text, in the order of the texts.
 * {@code inputTokens} and {@code providerCalls} count only what was really sent to the provider; {@code cacheHits} is how many texts were
 * answered from the cache instead.
 */
public record Embedded(List<float[]> vectors, String model, int dimensions, int inputTokens, int providerCalls, int cacheHits) {}
