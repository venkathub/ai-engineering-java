package com.aiengineering.embeddings.domain.model;

/** The three measures for two vectors typed in by hand, with each vector's length. */
public record MathView(int dimensions, double normA, double normB, double cosine, double dot, double euclidean) {}
