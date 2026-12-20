package com.aiengineering.embeddings.domain.rule;

import com.aiengineering.embeddings.domain.model.Measures;

/**
 * The geometry behind "semantic search". Pure Java, no library.
 * <ul>
 *   <li><b>dot</b>: multiply position by position and add up. Grows with how much the vectors point the same way AND with their lengths.</li>
 *   <li><b>norm</b>: the vector's length, the square root of its dot product with itself.</li>
 *   <li><b>cosine</b>: dot divided by both lengths, so only the DIRECTION counts. 1 = same direction, 0 = unrelated, -1 = opposite.</li>
 *   <li><b>euclidean</b>: the straight-line distance between the two points. 0 = identical; lower is closer.</li>
 *   <li><b>One fact worth knowing</b>: OpenAI's vectors have length 1. For such vectors dot equals cosine, and
 *       euclidean&sup2; = 2 - 2 &times; cosine, so all three measures put texts in the same order. They differ only for vectors that are
 *       not normalised.</li>
 * </ul>
 */
public final class VectorMath {
    private VectorMath() {}

    public static double dot(float[] a, float[] b) {
        sameSize(a, b);
        double sum = 0;
        for (int i = 0; i < a.length; i++) sum += (double) a[i] * b[i];
        return sum;
    }

    public static double norm(float[] a) {
        return Math.sqrt(dot(a, a));
    }

    /** Zero when either vector has no direction (all zeros): there is nothing to compare. */
    public static double cosine(float[] a, float[] b) {
        double na = norm(a), nb = norm(b);
        if (na == 0 || nb == 0) return 0;
        return dot(a, b) / (na * nb);
    }

    public static double euclidean(float[] a, float[] b) {
        sameSize(a, b);
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            double d = (double) a[i] - b[i];
            sum += d * d;
        }
        return Math.sqrt(sum);
    }

    public static Measures measures(float[] a, float[] b) {
        return new Measures(cosine(a, b), dot(a, b), euclidean(a, b));
    }

    /** The same direction with length 1. A zero vector stays as it is. */
    public static float[] normalise(float[] a) {
        double n = norm(a);
        float[] out = new float[a.length];
        if (n == 0) return out;
        for (int i = 0; i < a.length; i++) out[i] = (float) (a[i] / n);
        return out;
    }

    private static void sameSize(float[] a, float[] b) {
        if (a.length != b.length) {
            throw new IllegalArgumentException("Vectors must have the same number of dimensions (" + a.length + " and " + b.length
                    + "). Vectors from different models or sizes cannot be compared.");
        }
    }
}
