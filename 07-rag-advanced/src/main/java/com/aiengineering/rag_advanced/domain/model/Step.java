package com.aiengineering.rag_advanced.domain.model;

/** One stage of a retrieval, in the order it ran, with what it did in a sentence. A stage that was switched off is not listed. */
public record Step(String name, String detail) {}
