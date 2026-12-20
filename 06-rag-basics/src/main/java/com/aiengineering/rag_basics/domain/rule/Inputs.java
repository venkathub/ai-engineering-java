package com.aiengineering.rag_basics.domain.rule;

import com.aiengineering.rag_basics.domain.model.ChunkOptions;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * <b>Rule</b>: every value that arrives from outside is checked here, once. The limits also cap what one request can cost:
 * a document is embedded in full, and every used chunk is sent to the model again with each answer.
 */
public final class Inputs {
    public static final int TEXT_MAX = 50_000;
    public static final int QUESTION_MAX = 1_000;
    public static final int CHUNK_MIN = 100;
    public static final int CHUNK_MAX = 2_000;
    public static final int TOP_K_MAX = 10;
    public static final List<String> FILE_TYPES = List.of("pdf", "docx", "txt", "md");

    /** No dot and no slash: a source name is part of a URL ({@code /documents/{source}}) and must never look like a path or a file. */
    private static final Pattern SOURCE = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private Inputs() {}

    /** Control characters other than line break and tab (a NUL above all: Postgres cannot store one) are rejected before anything is paid for. */
    private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]");

    public static String text(String raw) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("Text must not be empty.");
        if (raw.length() > TEXT_MAX) throw new IllegalArgumentException("Text is limited to " + TEXT_MAX + " characters, this one has " + raw.length() + ".");
        if (CONTROL.matcher(raw).find()) throw new IllegalArgumentException("Text must not contain control characters (line breaks and tabs are fine).");
        return raw.strip();
    }

    /** Text that came out of a file: a parser may leave stray control characters (a form feed between pages), which are turned into spaces. */
    public static String extractedText(String raw) {
        return text(raw == null ? null : CONTROL.matcher(raw).replaceAll(" "));
    }

    public static String question(String raw) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("Question must not be empty.");
        if (raw.length() > QUESTION_MAX) throw new IllegalArgumentException("Question is limited to " + QUESTION_MAX + " characters.");
        return raw.strip();
    }

    public static String source(String raw) {
        if (raw == null || !SOURCE.matcher(raw).matches()) {
            throw new IllegalArgumentException("Source name must be 1 to 64 characters: letters, digits, underscore or hyphen.");
        }
        return raw;
    }

    /** Checks the file type by its extension and returns it in lower case. The content is still parsed as untrusted input afterwards. */
    public static String fileType(String filename) {
        String name = filename == null ? "" : filename.strip();
        int dot = name.lastIndexOf('.');
        String type = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!FILE_TYPES.contains(type)) throw new IllegalArgumentException("File type must be one of " + FILE_TYPES + ".");
        return type;
    }

    /** A source name made from a file name: the extension is dropped and every other character becomes a hyphen ("Refund Policy v2.pdf" gives "Refund-Policy-v2"). */
    public static String sourceFromFilename(String filename) {
        String name = filename == null ? "" : filename.strip();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) name = name.substring(slash + 1);
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        String clean = name.replaceAll("[^A-Za-z0-9_-]+", "-").replaceAll("^-+|-+$", "");
        if (clean.length() > 64) clean = clean.substring(0, 64);
        return source(clean);
    }

    /** Nothing given means the defaults. Overlap may be at most half the size, or chunks would mostly repeat each other. */
    public static ChunkOptions chunking(Integer size, Integer overlap, int defaultSize, int defaultOverlap) {
        int s = size == null ? defaultSize : size;
        if (s < CHUNK_MIN || s > CHUNK_MAX) throw new IllegalArgumentException("Chunk size must be " + CHUNK_MIN + " to " + CHUNK_MAX + " characters.");
        int o = overlap == null ? Math.min(defaultOverlap, s / 2) : overlap;
        if (o < 0 || o > s / 2) throw new IllegalArgumentException("Overlap must be 0 to " + (s / 2) + " characters (half the chunk size).");
        return new ChunkOptions(s, o);
    }

    public static int topK(Integer raw, int fallback) {
        int k = raw == null ? fallback : raw;
        if (k < 1 || k > TOP_K_MAX) throw new IllegalArgumentException("topK must be 1 to " + TOP_K_MAX + ".");
        return k;
    }

    public static double threshold(Double raw, double fallback) {
        double t = raw == null ? fallback : raw;
        if (Double.isNaN(t) || t < 0 || t > 1) throw new IllegalArgumentException("Threshold must be 0 to 1.");
        return t;
    }
}
