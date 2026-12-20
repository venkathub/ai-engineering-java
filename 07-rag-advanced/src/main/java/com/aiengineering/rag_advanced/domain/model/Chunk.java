package com.aiengineering.rag_advanced.domain.model;

/** One piece of a text. {@code start} and {@code end} are character positions in the original, so overlap is visible: a chunk can start before the previous one ended. */
public record Chunk(int index, String text, int start, int end) {}
