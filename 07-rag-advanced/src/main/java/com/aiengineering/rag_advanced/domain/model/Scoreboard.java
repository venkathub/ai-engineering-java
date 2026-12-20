package com.aiengineering.rag_advanced.domain.model;

import java.util.List;

/** Retrieval quality measured, not guessed: the same questions under each technique. */
public record Scoreboard(List<ScoreRow> rows, List<ScoreDetail> details) {
    public Scoreboard {
        rows = List.copyOf(rows);
        details = List.copyOf(details);
    }
}
