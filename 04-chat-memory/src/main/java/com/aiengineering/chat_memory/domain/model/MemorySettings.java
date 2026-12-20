package com.aiengineering.chat_memory.domain.model;

import java.util.List;

/** The settings in force, for the page and for Bruno: where history is kept, the defaults and the limits. */
public record MemorySettings(String store, List<String> strategies, int defaultWindow, int maxWindow, int defaultBudget, int maxBudget,
                             int summaryBatch, int maxMessageChars, String system) {}
