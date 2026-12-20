package com.aiengineering.embeddings.domain.model;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** The measure a ranking is sorted by. */
public enum Measure {
    COSINE, DOT, EUCLIDEAN;

    public String wire() { return name().toLowerCase(Locale.ROOT); }

    public static List<String> names() { return Arrays.stream(values()).map(Measure::wire).toList(); }

    /** A missing name means cosine, the usual choice for text. */
    public static Measure parse(String name) {
        if (name == null || name.isBlank()) return COSINE;
        for (Measure m : values()) if (m.wire().equals(name.strip().toLowerCase(Locale.ROOT))) return m;
        throw new IllegalArgumentException("Measure must be one of " + names() + ".");
    }

    /** The number this measure sorts by, turned so that higher always means closer. */
    public double closeness(Measures m) {
        return switch (this) {
            case COSINE -> m.cosine();
            case DOT -> m.dot();
            case EUCLIDEAN -> -m.euclidean();
        };
    }
}
