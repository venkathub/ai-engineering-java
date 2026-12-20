package com.aiengineering.embeddings.domain.model;

public record CacheStats(int entries, int maxEntries, long hits, long misses) {}
