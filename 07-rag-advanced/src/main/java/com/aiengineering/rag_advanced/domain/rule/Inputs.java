package com.aiengineering.rag_advanced.domain.rule;

import com.aiengineering.rag_advanced.domain.model.ChunkOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * <b>Rule</b>: every value that arrives from outside is checked here, once. The limits also cap what one request can cost: every
 * switch of the retrieval is another model call, and every wording searched is another embedding call.
 */
public final class Inputs {
    public static final int TEXT_MAX = 50_000;
    public static final int QUESTION_MAX = 1_000;
    public static final int CHUNK_MIN = 100;
    public static final int CHUNK_MAX = 2_000;
    public static final int TOP_K_MAX = 8;
    public static final int EXPAND_MAX = 3;
    public static final int HISTORY_LINES_MAX = 6;
    public static final int HISTORY_LINE_MAX = 500;

    /** Letters, digits, underscore, hyphen. Also what keeps a name safe as part of a URL and as a filter value. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]");

    private Inputs() {}

    /**
     * Whose documents a request works on. Required everywhere: there is no "all tenants". In this lab the caller names the tenant;
     * in a real service it is read from the signed-in user and a request can never choose it.
     */
    public static String tenant(String raw) {
        if (raw == null || !NAME.matcher(raw).matches()) {
            throw new IllegalArgumentException("tenant must be 1 to 64 characters: letters, digits, underscore or hyphen.");
        }
        return raw;
    }

    public static String source(String raw) {
        if (raw == null || !NAME.matcher(raw).matches()) {
            throw new IllegalArgumentException("Source name must be 1 to 64 characters: letters, digits, underscore or hyphen.");
        }
        return raw;
    }

    /** A source used as a search filter: nothing given means "all documents of the tenant". */
    public static String sourceFilter(String raw) {
        return raw == null || raw.isBlank() ? null : source(raw.strip());
    }

    public static String text(String raw) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("Text must not be empty.");
        if (raw.length() > TEXT_MAX) throw new IllegalArgumentException("Text is limited to " + TEXT_MAX + " characters, this one has " + raw.length() + ".");
        if (CONTROL.matcher(raw).find()) throw new IllegalArgumentException("Text must not contain control characters (line breaks and tabs are fine).");
        return raw.strip();
    }

    public static String question(String raw) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("Question must not be empty.");
        if (raw.length() > QUESTION_MAX) throw new IllegalArgumentException("Question is limited to " + QUESTION_MAX + " characters.");
        if (CONTROL.matcher(raw).find()) throw new IllegalArgumentException("Question must not contain control characters.");
        return raw.strip();
    }

    /** Earlier lines of the conversation, oldest first. Blank lines are dropped; nothing given means no history. */
    public static List<String> history(List<String> raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String line : raw) {
            if (line == null || line.isBlank()) continue;
            if (line.length() > HISTORY_LINE_MAX) throw new IllegalArgumentException("A history line is limited to " + HISTORY_LINE_MAX + " characters.");
            if (CONTROL.matcher(line).find()) throw new IllegalArgumentException("History must not contain control characters.");
            out.add(line.strip());
        }
        if (out.size() > HISTORY_LINES_MAX) throw new IllegalArgumentException("History is limited to " + HISTORY_LINES_MAX + " lines.");
        return out;
    }

    /** Nothing given means the defaults. Overlap may be at most half the size, or chunks would mostly repeat each other. */
    public static ChunkOptions chunking(Integer size, Integer overlap, int defaultSize, int defaultOverlap) {
        int s = size == null ? defaultSize : size;
        if (s < CHUNK_MIN || s > CHUNK_MAX) throw new IllegalArgumentException("Chunk size must be " + CHUNK_MIN + " to " + CHUNK_MAX + " characters.");
        int o = overlap == null ? Math.min(defaultOverlap, s / 2) : overlap;
        if (o < 0 || o > s / 2) throw new IllegalArgumentException("Overlap must be 0 to " + (s / 2) + " characters (half the chunk size).");
        return new ChunkOptions(s, o);
    }

    /** The size of the small pieces of parent-child chunking: at least the minimum, at most the size of the parent. */
    public static int childSize(Integer raw, int fallback, int chunkSize) {
        int c = raw == null ? Math.min(fallback, chunkSize) : raw;
        if (c < CHUNK_MIN || c > chunkSize) throw new IllegalArgumentException("Child size must be " + CHUNK_MIN + " to " + chunkSize + " characters (the chunk size).");
        return c;
    }

    public static int topK(Integer raw, int fallback) {
        int k = raw == null ? fallback : raw;
        if (k < 1 || k > TOP_K_MAX) throw new IllegalArgumentException("topK must be 1 to " + TOP_K_MAX + ".");
        return k;
    }

    /** How many other wordings to search with. Nothing given or 0 means none. */
    public static int expand(Integer raw) {
        int n = raw == null ? 0 : raw;
        if (n < 0 || n > EXPAND_MAX) throw new IllegalArgumentException("expand must be 0 to " + EXPAND_MAX + ".");
        return n;
    }

    public static double threshold(Double raw, double fallback) {
        double t = raw == null ? fallback : raw;
        if (Double.isNaN(t) || t < 0 || t > 1) throw new IllegalArgumentException("Threshold must be 0 to 1.");
        return t;
    }
}
