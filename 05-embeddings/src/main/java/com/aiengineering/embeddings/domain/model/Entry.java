package com.aiengineering.embeddings.domain.model;

/** One stored text with its vector. The vector is what search compares; the text is what the caller gets back. */
public record Entry(int id, String text, float[] vector) {}
