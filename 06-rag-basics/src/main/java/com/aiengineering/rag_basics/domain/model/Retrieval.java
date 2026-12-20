package com.aiengineering.rag_basics.domain.model;

import java.util.List;

/** The closest chunks to a question, best first. {@code used} of them passed the threshold and would go into the prompt. */
public record Retrieval(String question, int topK, double threshold, int used, List<Hit> hits) {
    public List<Hit> usedHits() {
        return hits.stream().filter(Hit::used).toList();
    }
}
