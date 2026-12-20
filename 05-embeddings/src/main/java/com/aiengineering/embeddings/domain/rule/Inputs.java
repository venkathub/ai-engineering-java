package com.aiengineering.embeddings.domain.rule;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** The limits on what a caller may send. Every limit is also a cost limit: text length and list size decide what one request can spend. */
public final class Inputs {
    public static final int TEXT_MAX = 2000;
    public static final int TEXTS_MAX = 50;
    public static final int DIMENSIONS_MIN = 8;
    public static final int HAND_VECTOR_MAX = 64;
    /**
     * No dot on purpose: a name must never look like a file. The shared access filter once let every path ending in .html, .js, .css or
     * .ico through as a static file, so an index called {@code notes.js} was readable and deletable at {@code /index/notes.js} without the
     * access key. The filter no longer does that for API paths; this rule stays as a second lock on the same door.
     */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private Inputs() {}

    public static String text(String text, String what) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException(what + " must not be empty.");
        String clean = text.strip();
        if (clean.length() > TEXT_MAX) throw new IllegalArgumentException(what + " must be at most " + TEXT_MAX + " characters.");
        return clean;
    }

    /** Between {@code min} and {@code max} texts, each within the text limit. */
    public static List<String> texts(List<String> texts, int min, int max) {
        if (texts == null || texts.size() < min || texts.size() > max) throw new IllegalArgumentException("Texts must be a list of " + min + " to " + max + " entries.");
        List<String> clean = new ArrayList<>(texts.size());
        for (String t : texts) clean.add(text(t, "Each text"));
        return List.copyOf(clean);
    }

    public static String name(String name) {
        if (name == null || !NAME.matcher(name).matches()) throw new IllegalArgumentException("Index name must be 1 to 64 characters: letters, digits, underscore or hyphen.");
        return name;
    }

    /** Null means the model's own size. A shorter size is allowed, a longer one does not exist. */
    public static Integer dimensions(Integer requested, int modelMax) {
        if (requested == null) return null;
        if (requested < DIMENSIONS_MIN || requested > modelMax) throw new IllegalArgumentException("Dimensions must be " + DIMENSIONS_MIN + " to " + modelMax + " for this model.");
        return requested == modelMax ? null : requested;
    }

    public static int topK(Integer requested) {
        int k = requested == null ? 3 : requested;
        if (k < 1 || k > TEXTS_MAX) throw new IllegalArgumentException("topK must be 1 to " + TEXTS_MAX + ".");
        return k;
    }

    /** A cosine value: -1 to 1. */
    public static double score(Double requested, double fallback, String what) {
        double s = requested == null ? fallback : requested;
        if (Double.isNaN(s) || s < -1 || s > 1) throw new IllegalArgumentException(what + " must be between -1 and 1.");
        return s;
    }

    /**
     * What came back from the model must be what was asked for: one vector per text, each of the expected size. A provider or gateway
     * that ignores {@code dimensions}, or a wrong size in the configuration, would otherwise be accepted and cached under the wrong size.
     * This is a server-side fault, not a caller mistake, so it is an {@link IllegalStateException}.
     */
    public static void returned(List<float[]> vectors, int texts, int expectedSize, String model) {
        if (vectors == null || vectors.size() != texts) {
            throw new IllegalStateException("The embedding model returned " + (vectors == null ? 0 : vectors.size()) + " vectors for " + texts + " texts.");
        }
        for (float[] v : vectors) {
            if (v == null || v.length != expectedSize) {
                throw new IllegalStateException("The embedding model " + model + " returned a vector of " + (v == null ? 0 : v.length) + " numbers where "
                        + expectedSize + " were expected. Check app.embeddings.models and whether the provider supports the requested size.");
            }
        }
    }

    /** A vector typed in by hand, for the free geometry endpoint. */
    public static float[] handVector(List<Double> numbers, String what) {
        if (numbers == null || numbers.isEmpty() || numbers.size() > HAND_VECTOR_MAX) throw new IllegalArgumentException(what + " must have 1 to " + HAND_VECTOR_MAX + " numbers.");
        float[] out = new float[numbers.size()];
        for (int i = 0; i < out.length; i++) {
            Double d = numbers.get(i);
            if (d == null || d.isNaN() || d.isInfinite() || Math.abs(d) > 1e6) throw new IllegalArgumentException(what + " must hold ordinary numbers.");
            out[i] = d.floatValue();
        }
        return out;
    }
}
