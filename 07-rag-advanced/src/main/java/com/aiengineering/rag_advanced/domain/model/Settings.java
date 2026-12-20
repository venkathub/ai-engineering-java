package com.aiengineering.rag_advanced.domain.model;

import java.util.List;

/** What the page needs to know before the first call: defaults, limits and what the sample holds. */
public record Settings(String store, List<String> strategies, List<String> modes, int chunkSize, int overlap, int childSize, int topK, int candidates,
                       double threshold, int expand, int rerankMin, int textMax, int maxDocuments, int maxChunksPerDocument, List<String> tenants,
                       List<String> sampleSources) {
    public Settings {
        strategies = List.copyOf(strategies);
        modes = List.copyOf(modes);
        tenants = List.copyOf(tenants);
        sampleSources = List.copyOf(sampleSources);
    }
}
