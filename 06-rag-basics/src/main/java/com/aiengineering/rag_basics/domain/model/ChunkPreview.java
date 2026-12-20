package com.aiengineering.rag_basics.domain.model;

import java.util.List;

/** What ingesting would store, without storing or embedding anything. {@code estimatedTokens} is characters divided by 4, a rough guide to the embedding cost. */
public record ChunkPreview(int size, int overlap, int characters, int estimatedTokens, List<Chunk> chunks) {}
