package com.aiengineering.rag_basics.domain.model;

import java.util.List;

/** What a framework's retrieval step produced: the final user message it built, and the chunks it retrieved to build it. */
public record Augmented(String prompt, List<Scored> retrieved) {}
