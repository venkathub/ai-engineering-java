package com.aiengineering.rag_advanced.domain.model;

import java.util.Arrays;
import java.util.List;

/**
 * Which search finds the candidates.
 * <ul>
 *   <li>{@link #VECTOR}: by meaning. Finds "money back" for a text that says "refund"; confuses codes that look alike (NW-3717, NW-7317).</li>
 *   <li>{@link #KEYWORD}: by words (Postgres full-text search). Finds an exact code or name; finds nothing when the question uses other words than the text.</li>
 *   <li>{@link #HYBRID}: both, merged by rank. The two fail on opposite questions, so together they fail less.</li>
 * </ul>
 */
public enum SearchMode {
    VECTOR("vector"), KEYWORD("keyword"), HYBRID("hybrid");

    private final String wire;

    SearchMode(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    public boolean usesVectors() {
        return this != KEYWORD;
    }

    public boolean usesKeywords() {
        return this != VECTOR;
    }

    public static List<String> names() {
        return Arrays.stream(values()).map(SearchMode::wire).toList();
    }

    /** Nothing given means plain vector search, the baseline of module 06. */
    public static SearchMode parse(String raw) {
        if (raw == null || raw.isBlank()) return VECTOR;
        for (SearchMode m : values()) if (m.wire.equals(raw.strip())) return m;
        throw new IllegalArgumentException("mode must be one of " + names() + ".");
    }
}
