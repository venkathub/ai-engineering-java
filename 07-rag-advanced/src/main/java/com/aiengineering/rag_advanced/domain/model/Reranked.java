package com.aiengineering.rag_advanced.domain.model;

import java.util.List;

/** The model's scores for a list of candidates, in the order they were given. {@code scores} is null when the reply could not be read: the order is then kept. */
public record Reranked(List<Integer> scores, int inputTokens, int outputTokens) {
    public Reranked {
        scores = scores == null ? null : List.copyOf(scores);
    }
}
