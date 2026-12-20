package com.aiengineering.rag_advanced.domain.model;

import java.util.List;

/** An answer whose retrieval and prompt were built by Spring AI's {@code RetrievalAugmentationAdvisor}. */
public record FrameworkAnswer(String tenant, String question, String answer, boolean modelCalled, List<Scored> retrieved, GroundedPrompt prompt,
                              int inputTokens, int outputTokens) {
    public FrameworkAnswer {
        retrieved = List.copyOf(retrieved);
    }
}
