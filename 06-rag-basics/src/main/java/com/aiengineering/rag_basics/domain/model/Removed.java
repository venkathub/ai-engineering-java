package com.aiengineering.rag_basics.domain.model;

/** The result of a delete. Deleting what is not there removes 0 chunks and is not an error. */
public record Removed(String source, int removedChunks) {}
