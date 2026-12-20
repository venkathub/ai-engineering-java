package com.aiengineering.rag_advanced.domain.model;

/** One numbered passage of the prompt: the context of a used chunk. */
public record Passage(int number, String source, int index, String section, String text) {}
