package com.aiengineering.rag_advanced.domain.model;

import java.util.List;

/**
 * One question of the scoreboard with what a correct retrieval must contain.
 *
 * @param expect a piece of text that only the right chunk contains
 * @param why    which weakness of plain vector search this question tests
 */
public record Probe(String tenant, String question, List<String> history, String expect, String why) {
    public Probe {
        history = List.copyOf(history);
    }
}
