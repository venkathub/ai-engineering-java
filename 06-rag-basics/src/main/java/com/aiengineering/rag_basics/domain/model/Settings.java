package com.aiengineering.rag_basics.domain.model;

import java.util.List;

/** What the page needs to know before the first call: defaults, limits and where the vectors are kept. */
public record Settings(String store, int chunkSize, int overlap, int topK, double threshold, List<String> styles, List<String> fileTypes,
                       int maxTextCharacters, int maxDocuments, int maxChunksPerDocument, List<String> sampleSources) {}
