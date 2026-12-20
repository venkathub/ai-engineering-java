package com.aiengineering.rag_advanced.domain.model;

import java.util.Arrays;
import java.util.List;

/**
 * How a document is cut into the pieces that get a vector.
 * <ul>
 *   <li>{@link #FIXED}: by size only, as in module 06. Knows nothing about the document's structure.</li>
 *   <li>{@link #HEADINGS}: one section per heading; the heading is kept at the top of each piece, so a piece says what it is about.</li>
 *   <li>{@link #PARENT_CHILD}: small pieces are searched (a small piece matches a question precisely), but the whole section they come
 *       from is what the model reads (a small piece alone often lacks the sentence that holds the answer).</li>
 * </ul>
 */
public enum ChunkStrategy {
    FIXED("fixed"), HEADINGS("headings"), PARENT_CHILD("parent-child");

    private final String wire;

    ChunkStrategy(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    public static List<String> names() {
        return Arrays.stream(values()).map(ChunkStrategy::wire).toList();
    }

    /** Nothing given means {@code fallback}. */
    public static ChunkStrategy parse(String raw, ChunkStrategy fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        for (ChunkStrategy s : values()) if (s.wire.equals(raw.strip())) return s;
        throw new IllegalArgumentException("strategy must be one of " + names() + ".");
    }
}
