package com.aiengineering.rag_basics.domain.model;

/** A chunk as the store keeps it. {@code source} is the document it came from and {@code index} its position there (1 is the first). */
public record StoredChunk(String id, String source, int index, String text) {}
