package com.aiengineering.rag_advanced.domain.model;

import java.util.List;

/**
 * A grounded answer and everything needed to check it.
 *
 * @param modelCalled      false when the retrieval found nothing usable: the fixed "I don't know" reply is returned and no answer call is paid for
 * @param citations        the passages the answer cited, in the order they first appear
 * @param unknownCitations numbers the answer cited that were not in the prompt (a made-up reference)
 * @param prompt           what the model received; null when it was not called
 * @param inputTokens      of the answer call only; the helper calls of the retrieval are counted in {@code retrieval}
 */
public record Answer(String question, String answer, boolean modelCalled, boolean saidUnknown, Retrieval retrieval, List<Citation> citations,
                     List<Integer> unknownCitations, GroundedPrompt prompt, int inputTokens, int outputTokens) {
    public Answer {
        citations = List.copyOf(citations);
        unknownCitations = List.copyOf(unknownCitations);
    }
}
