package com.aiengineering.embeddings.domain.model;

/** The same texts embedded twice: all in one request, and one request each. */
public record BatchReport(int texts, String model, CallCost batched, CallCost oneByOne, boolean sameVectors) {}
