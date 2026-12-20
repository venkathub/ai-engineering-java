package com.aiengineering.embeddings.domain.model;

/** An index is tied to ONE model and ONE vector size: vectors of different models or sizes cannot be compared. */
public record IndexInfo(String name, String model, int dimensions, int items, long bytes) {}
