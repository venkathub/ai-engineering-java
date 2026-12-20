package com.aiengineering.embeddings.domain.model;

/** What one way of calling the provider cost. */
public record CallCost(int providerCalls, long millis, int inputTokens) {}
