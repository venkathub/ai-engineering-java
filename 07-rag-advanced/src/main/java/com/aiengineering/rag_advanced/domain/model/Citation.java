package com.aiengineering.rag_advanced.domain.model;

/** A passage number the answer cited, resolved to the chunk it stands for. */
public record Citation(int number, String source, int index) {}
