package com.aiengineering.rag_advanced.domain.model;

import java.util.List;

/** What a text would become with the given strategy and sizes. Nothing is stored or embedded. {@code searchedTokens} is an estimate for the embedded texts. */
public record ChunkPreview(String strategy, int chunkSize, int overlap, int childSize, int characters, int searchedTokens, int distinctContexts, List<Piece> pieces) {
    public ChunkPreview {
        pieces = List.copyOf(pieces);
    }
}
