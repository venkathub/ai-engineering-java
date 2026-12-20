package com.aiengineering.rag_advanced.domain.port;

import com.aiengineering.rag_advanced.domain.model.Augmented;

import java.util.List;

/**
 * <b>Port</b>: the retrieve-and-build-the-prompt part done by a framework instead of by this module's own steps.
 * The adapter is Spring AI's {@code RetrievalAugmentationAdvisor}.
 */
public interface FrameworkRag {
    Augmented augment(String tenant, String question, List<String> history, boolean rewrite, int expand, int topK, double threshold);
}
