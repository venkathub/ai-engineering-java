package com.aiengineering.rag_basics.domain.model;

/** A stored chunk and how close it is to a question (cosine similarity: 1 is the same direction, 0 is unrelated). */
public record Scored(StoredChunk chunk, double score) {}
