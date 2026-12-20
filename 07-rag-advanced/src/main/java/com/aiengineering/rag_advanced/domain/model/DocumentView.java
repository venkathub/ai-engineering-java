package com.aiengineering.rag_advanced.domain.model;

import java.util.List;

/** A document with its chunks, in order. */
public record DocumentView(String tenant, String source, int characters, List<StoredChunk> chunks) {
    public DocumentView {
        chunks = List.copyOf(chunks);
    }
}
