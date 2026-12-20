package com.aiengineering.embeddings.domain.rule;

import com.aiengineering.embeddings.domain.model.Pair;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Grouping by a threshold: two texts belong together when their cosine similarity is at or above it, and groups join through shared members.
 * <ul>
 *   <li><b>Uses</b>: finding near-duplicates (a high threshold) and rough topics (a lower one).</li>
 *   <li><b>The catch</b>: groups chain. If A is close to B and B to C, all three land in one group even when A and C are not close. Real
 *       clustering (k-means, HDBSCAN) handles that; this is the smallest version that shows the idea.</li>
 *   <li><b>The threshold depends on the model</b>: a value that means "duplicate" for one model can mean "vaguely related" for another.
 *       Look at real scores before choosing one.</li>
 * </ul>
 */
public final class Groups {
    private Groups() {}

    /** Every text against every text. Symmetric: comparing a with b is comparing b with a. */
    public static List<List<Double>> matrix(List<float[]> vectors) {
        List<List<Double>> rows = new ArrayList<>();
        for (float[] a : vectors) {
            List<Double> row = new ArrayList<>();
            for (float[] b : vectors) row.add(VectorMath.cosine(a, b));
            rows.add(List.copyOf(row));
        }
        return List.copyOf(rows);
    }

    /** Every pair of texts with its similarity, closest first. */
    public static List<Pair> pairs(List<String> texts, List<float[]> vectors) {
        List<Pair> out = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            for (int j = i + 1; j < texts.size(); j++) out.add(new Pair(texts.get(i), texts.get(j), VectorMath.cosine(vectors.get(i), vectors.get(j))));
        }
        out.sort(Comparator.comparingDouble(Pair::cosine).reversed());
        return out;
    }

    /** Groups in the order of their first text; a text close to nothing is a group of one. */
    public static List<List<String>> of(List<String> texts, List<float[]> vectors, double threshold) {
        int n = texts.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (VectorMath.cosine(vectors.get(i), vectors.get(j)) >= threshold) parent[find(parent, j)] = find(parent, i);
            }
        }
        Map<Integer, List<String>> groups = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) groups.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(texts.get(i));
        return groups.values().stream().map(List::copyOf).toList();
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) i = parent[i] = parent[parent[i]];
        return i;
    }
}
