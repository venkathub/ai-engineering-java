package com.aiengineering.embeddings.domain.model;

/** Which embedding model to use and how long the vectors should be. {@code dimensions} null means the model's own size. */
public record EmbedOptions(String model, Integer dimensions) {}
