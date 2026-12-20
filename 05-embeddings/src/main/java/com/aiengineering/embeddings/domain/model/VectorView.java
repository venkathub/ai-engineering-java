package com.aiengineering.embeddings.domain.model;

import java.util.List;

/** One vector, described: you cannot read 1536 numbers, but you can read their count, their length and the first few. */
public record VectorView(String text, String model, int dimensions, double norm, List<Float> first, int bytes, int inputTokens, boolean cached) {}
