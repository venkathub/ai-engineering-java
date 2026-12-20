package com.aiengineering.rag_basics.domain.model;

/** A passage number the answer cited, resolved to the chunk it stands for. */
public record Citation(int number, String source, int index) {}
