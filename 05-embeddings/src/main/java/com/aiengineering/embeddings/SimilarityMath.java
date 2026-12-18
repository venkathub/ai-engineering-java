package com.aiengineering.embeddings;

/**
 * Pure-Java vector math, written by YOU to understand what vector DBs do internally.
 *
 * <ul>
 *   <li><b>What</b>: cosine similarity between two embeddings.</li>
 *   <li><b>Why</b>: demystifies "semantic search" - it is just geometry.</li>
 *   <li><b>When</b>: learning, unit tests, tiny in-memory searches. Use a vector DB at scale.</li>
 *   <li><b>Where</b>: stateless utility, no Spring needed.</li>
 *   <li><b>Who</b>: reused by EmbeddingExplorer and tests.</li>
 *   <li><b>Which</b>: cosine ignores length, compares direction (1 = same, 0 = unrelated).</li>
 *   <li><b>How</b>: dot(a,b) / (|a| * |b|).</li>
 * </ul>
 */
public final class SimilarityMath {
    private SimilarityMath() {}

    public static double cosine(float[] a, float[] b) {
        if (a.length != b.length) throw new IllegalArgumentException("Vectors must have same dimension");
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        if (na == 0 || nb == 0) return 0; // zero vector has no direction
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
