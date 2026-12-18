package com.aiengineering.evaluation;

import java.util.List;

/**
 * Classic information-retrieval metrics for RAG (module 06/07).
 *
 * <ul>
 *   <li><b>What</b>: hit-rate@k and MRR - "was the right chunk in the top k, and how high?".</li>
 *   <li><b>Why</b>: separates retrieval problems from generation problems.</li>
 *   <li><b>When</b>: whenever you change chunking, embeddings, filters or reranking.</li>
 *   <li><b>Where</b>: pure Java, no LLM needed -> fast and free.</li>
 *   <li><b>Who</b>: AI engineer.</li>
 *   <li><b>Which</b>: needs labelled (question -> relevant document ids) data.</li>
 *   <li><b>How</b>: compare retrieved ids to expected ids.</li>
 * </ul>
 */
public final class RetrievalMetrics {
    private RetrievalMetrics() {}

    public static double hitRateAtK(List<List<String>> retrievedPerQuestion, List<String> expectedIds, int k) {
        if (retrievedPerQuestion.size() != expectedIds.size()) throw new IllegalArgumentException("size mismatch");
        if (expectedIds.isEmpty()) return 0;
        long hits = 0;
        for (int i = 0; i < expectedIds.size(); i++) {
            List<String> top = retrievedPerQuestion.get(i);
            if (top.subList(0, Math.min(k, top.size())).contains(expectedIds.get(i))) hits++;
        }
        return (double) hits / expectedIds.size();
    }

    /** Mean Reciprocal Rank: average of 1/rank of the first correct hit (0 when absent). Rewards ranking the right chunk FIRST. */
    public static double mrr(List<List<String>> retrievedPerQuestion, List<String> expectedIds) {
        if (retrievedPerQuestion.size() != expectedIds.size()) throw new IllegalArgumentException("size mismatch");
        if (expectedIds.isEmpty()) return 0;
        double sum = 0;
        for (int i = 0; i < expectedIds.size(); i++) {
            int idx = retrievedPerQuestion.get(i).indexOf(expectedIds.get(i));
            if (idx >= 0) sum += 1.0 / (idx + 1);
        }
        return sum / expectedIds.size();
    }
}
