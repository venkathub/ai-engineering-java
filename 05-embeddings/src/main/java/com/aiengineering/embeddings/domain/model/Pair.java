package com.aiengineering.embeddings.domain.model;

/** Two texts and how close they are. */
public record Pair(String a, String b, double cosine) {}
