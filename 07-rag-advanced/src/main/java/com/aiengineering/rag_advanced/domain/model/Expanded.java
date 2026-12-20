package com.aiengineering.rag_advanced.domain.model;

import java.util.List;

/** A question and other wordings of it. {@code queries} starts with the question itself. */
public record Expanded(String question, List<String> queries, int inputTokens, int outputTokens) {
    public Expanded {
        queries = List.copyOf(queries);
    }
}
