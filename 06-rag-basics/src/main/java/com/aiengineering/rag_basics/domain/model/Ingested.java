package com.aiengineering.rag_basics.domain.model;

/** The result of one ingest. {@code replacedChunks} is how many chunks of an earlier version of the same source were removed. */
public record Ingested(String source, int characters, int chunks, int replacedChunks, int chunkSize, int overlap) {}
