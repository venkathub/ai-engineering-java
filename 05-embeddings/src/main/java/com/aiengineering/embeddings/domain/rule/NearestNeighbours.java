package com.aiengineering.embeddings.domain.rule;

import com.aiengineering.embeddings.domain.model.Entry;
import com.aiengineering.embeddings.domain.model.Hit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Vector search in its plainest form: compare the query with EVERY stored vector, keep the best K.
 * <ul>
 *   <li><b>minScore</b>: top-K alone always returns K results, even when nothing is relevant. A threshold lets search answer "nothing
 *       found", which is what keeps a RAG system from answering with unrelated text.</li>
 *   <li><b>Cost</b>: one comparison per stored vector, on every search. Fine for hundreds; a vector database uses an index (HNSW, IVF) to
 *       look at only a small part of millions, trading a little accuracy for speed. That is "approximate nearest neighbour".</li>
 *   <li>Ties keep the order in which the texts were added, so results are repeatable.</li>
 * </ul>
 */
public final class NearestNeighbours {
    private NearestNeighbours() {}

    public static List<Hit> top(float[] query, List<Entry> entries, int k, double minScore) {
        List<Hit> hits = new ArrayList<>();
        for (Entry e : entries) {
            double score = VectorMath.cosine(query, e.vector());
            if (score >= minScore) hits.add(new Hit(e.id(), e.text(), score));
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed().thenComparingInt(Hit::id));
        return hits.size() > k ? List.copyOf(hits.subList(0, k)) : List.copyOf(hits);
    }
}
