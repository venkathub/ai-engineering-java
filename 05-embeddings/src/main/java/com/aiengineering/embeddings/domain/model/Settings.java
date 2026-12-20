package com.aiengineering.embeddings.domain.model;

import java.util.List;
import java.util.Map;

public record Settings(String defaultModel, Map<String, Integer> models, List<String> measures, int maxTextChars, int maxTexts, int minDimensions,
                       int maxIndexes, int maxItemsPerIndex, int cacheMaxEntries) {}
