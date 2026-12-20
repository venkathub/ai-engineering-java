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
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]{1,64}");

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
        if (name == null || !NAME.matcher(name).matches()) throw new IllegalArgumentException("Index name must be 1 to 64 characters: letters, digits, dot, underscore or hyphen.");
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
