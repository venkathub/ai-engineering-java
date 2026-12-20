package com.aiengineering.rag_advanced.domain.model;

import java.util.Map;

/** One scoreboard question with the place of the right chunk under each technique; 0 means it was not found. */
public record ScoreDetail(String question, String why, String expect, Map<String, Integer> rank) {
    public ScoreDetail {
        rank = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(rank));
    }
}
