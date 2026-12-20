package com.aiengineering.rag_basics.domain.port;

import com.aiengineering.rag_basics.domain.model.Augmented;

/**
 * <b>Port</b>: a framework's ready-made "retrieve and build the prompt" step, to compare with the hand-built one.
 * The model call itself stays with {@link Assistant}.
 */
public interface FrameworkRag {
    Augmented augment(String question, int topK, double threshold);
}
