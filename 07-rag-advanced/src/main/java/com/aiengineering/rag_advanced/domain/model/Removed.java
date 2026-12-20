package com.aiengineering.rag_advanced.domain.model;

/** The result of deleting one document. */
public record Removed(String tenant, String source, int removedChunks) {}
