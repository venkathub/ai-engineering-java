package com.aiengineering.rag_advanced.infrastructure.vectorstore;

import com.aiengineering.rag_advanced.domain.model.Scored;
import com.aiengineering.rag_advanced.domain.model.StoredChunk;
import org.springframework.ai.document.Document;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The translation between this module's {@link StoredChunk} and Spring AI's {@link Document}. A {@code Document} is text plus a
 * metadata map, stored as JSON next to the vector. The map carries what makes filtering and parent-child chunking possible:
 * {@code tenant} and {@code source} (to filter by), {@code index} and {@code section} (to show), and {@code context} (the text for the prompt).
 * <p>None of it is part of the vector: {@code spring.ai.openai.embedding.metadata-mode} is {@code none}, so only the chunk text is
 * embedded. With Spring AI's default the whole parent section would be embedded together with every child, and the small precise
 * piece would be gone.
 */
public final class ChunkDocuments {
    public static final String TENANT = "tenant";
    public static final String SOURCE = "source";
    public static final String INDEX = "index";
    public static final String SECTION = "section";
    public static final String CONTEXT = "context";

    private ChunkDocuments() {}

    private static final java.util.regex.Pattern PLAIN = java.util.regex.Pattern.compile("[A-Za-z0-9_-]{1,64}");

    /** True for a value that is safe inside a Spring AI filter expression, which ends up as text in the SQL statement. */
    public static boolean plainName(String value) {
        return value != null && PLAIN.matcher(value).matches();
    }

    public static Document toDocument(StoredChunk chunk) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put(TENANT, chunk.tenant());
        metadata.put(SOURCE, chunk.source());
        metadata.put(INDEX, chunk.index());
        metadata.put(SECTION, chunk.section());
        if (!chunk.context().equals(chunk.text())) metadata.put(CONTEXT, chunk.context());   // only when it differs: no need to store the text twice
        return new Document(chunk.id(), chunk.text(), metadata);
    }

    public static StoredChunk toChunk(Document document) {
        Map<String, Object> m = document.getMetadata();
        Object index = m.get(INDEX);
        Object context = m.get(CONTEXT);
        return new StoredChunk(document.getId(), text(m.get(TENANT)), text(m.get(SOURCE)), index instanceof Number n ? n.intValue() : 0, text(m.get(SECTION)),
                document.getText(), context instanceof String s && !s.isEmpty() ? s : document.getText());
    }

    public static Scored toScored(Document document) {
        return new Scored(toChunk(document), document.getScore() == null ? 0 : document.getScore());
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }
}
