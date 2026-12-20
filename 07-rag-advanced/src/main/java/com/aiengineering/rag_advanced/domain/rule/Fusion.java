package com.aiengineering.rag_advanced.domain.rule;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>Rule</b>: merges several ranked lists into one (reciprocal rank fusion).
 * <ul>
 *   <li><b>Why not add the scores</b>: a cosine similarity (0.4) and a keyword rank (0.2) are different units. Their places in the
 *       list are comparable: first is first in both.</li>
 *   <li><b>How</b>: every list gives a chunk {@code 1 / (60 + place)} points and the points are added. A chunk that two searches both
 *       put near the top beats one that a single search put first. The 60 keeps one first place from outweighing everything else;
 *       it is the usual value and rarely needs changing.</li>
 * </ul>
 */
public final class Fusion {
    public static final int K = 60;

    private Fusion() {}

    /** Ids with their points, best first. Equal points keep the order in which the ids were first seen. */
    public static Map<String, Double> reciprocalRank(List<List<String>> rankedIds) {
        Map<String, Double> points = new LinkedHashMap<>();
        for (List<String> list : rankedIds) {
            for (int place = 0; place < list.size(); place++) points.merge(list.get(place), 1.0 / (K + place + 1), Double::sum);
        }
        List<Map.Entry<String, Double>> ordered = new ArrayList<>(points.entrySet());
        ordered.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));   // a stable sort: ties keep first-seen order
        Map<String, Double> out = new LinkedHashMap<>();
        for (Map.Entry<String, Double> e : ordered) out.put(e.getKey(), e.getValue());
        return out;
    }
}
