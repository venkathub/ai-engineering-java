package com.aiengineering.rag_advanced.domain.model;

import java.util.List;

/** What Spring AI's modular RAG advisor produced: the user message it built and the documents it put into it. */
public record Augmented(String prompt, List<Scored> retrieved) {
    public Augmented {
        retrieved = List.copyOf(retrieved);
    }
}
