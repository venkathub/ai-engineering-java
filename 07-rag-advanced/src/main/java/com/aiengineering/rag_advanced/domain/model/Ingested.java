package com.aiengineering.rag_advanced.domain.model;

/** The result of adding one document. {@code replacedChunks} is above 0 when the source existed before for this tenant. */
public record Ingested(String tenant, String source, String strategy, int characters, int chunks, int replacedChunks) {}
