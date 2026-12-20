package com.aiengineering.rag_advanced.domain.model;

/** How a text is cut: at most {@code size} characters per chunk, and {@code overlap} characters repeated from the end of the previous chunk. */
public record ChunkOptions(int size, int overlap) {}
