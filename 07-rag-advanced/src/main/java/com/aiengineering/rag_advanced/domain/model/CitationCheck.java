package com.aiengineering.rag_advanced.domain.model;

import java.util.List;

/**
 * What the citation check found in one answer.
 *
 * @param citations   the cited passages that really were in the prompt
 * @param unknown     cited numbers that were never in the prompt: made-up references
 * @param saidUnknown the answer contains the agreed "I don't know" sentence
 */
public record CitationCheck(List<Citation> citations, List<Integer> unknown, boolean saidUnknown) {
    public CitationCheck {
        citations = List.copyOf(citations);
        unknown = List.copyOf(unknown);
    }
}
