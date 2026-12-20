package com.aiengineering.embeddings.domain.model;

/** Three ways to compare two vectors. Cosine and dot: higher is closer. Euclidean: lower is closer. */
public record Measures(double cosine, double dot, double euclidean) {}
