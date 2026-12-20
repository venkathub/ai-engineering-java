package com.aiengineering.rag_advanced.domain.model;

/** A chunk with the score one search gave it. A vector score is a cosine similarity (0 to 1); a keyword score is Postgres's rank and only orders hits. */
public record Scored(StoredChunk chunk, double score) {}
