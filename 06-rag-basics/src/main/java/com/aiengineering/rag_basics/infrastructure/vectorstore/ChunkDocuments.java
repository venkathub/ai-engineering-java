package com.aiengineering.rag_basics.infrastructure.vectorstore;

import com.aiengineering.rag_basics.domain.model.Scored;
import com.aiengineering.rag_basics.domain.model.StoredChunk;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.Map;

/**
 * The translation between this module's {@link StoredChunk} and Spring AI's {@link Document}, shared by both store adapters.
 * A {@code Document} is text plus a metadata map; {@code source} and {@code index} travel in that map and are stored next to the vector.
 * They are not part of the vector: {@code spring.ai.openai.embedding.metadata-mode} is {@code none} in this module, so only the chunk text
 * is embedded (Spring AI's default would put "source: ..." and "index: ..." in front of the text before embedding it).
 */
public final class ChunkDocuments {
    public static final String SOURCE = "source";
    public static final String INDEX = "index";

    private ChunkDocuments() {}

    public static Document toDocument(StoredChunk chunk) {
        return new Document(chunk.id(), chunk.text(), Map.of(SOURCE, chunk.source(), INDEX, chunk.index()));
    }

    public static StoredChunk toChunk(Document document) {
        Object index = document.getMetadata().get(INDEX);
        return new StoredChunk(document.getId(), String.valueOf(document.getMetadata().get(SOURCE)), index instanceof Number n ? n.intValue() : 0, document.getText());
    }

    public static Scored toScored(Document document) {
        return new Scored(toChunk(document), document.getScore() == null ? 0 : document.getScore());
    }

    /**
     * The {@code k} nearest documents with a score above 0: the threshold is this module's own rule, applied afterwards.
     * A score of 0 means the vectors share no direction at all. pgvector leaves such rows out even when asked for "all" (its
     * condition is distance below 1), the in-memory store returns them; filtering here makes both stores answer alike.
     */
    public static List<Scored> nearest(VectorStore store, String question, int k) {
        List<Document> found = store.similaritySearch(SearchRequest.builder().query(question).topK(k).similarityThresholdAll().build());
        return found == null ? List.of() : found.stream().map(ChunkDocuments::toScored).filter(s -> s.score() > 0).toList();
    }
}
