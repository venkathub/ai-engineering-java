package com.aiengineering.rag_basics.domain.model;

import java.util.List;

/** One document with the chunks stored for it, in order. */
public record DocumentView(String source, int characters, List<StoredChunk> chunks) {}
