package com.aiengineering.llm_fundamentals.domain.model;

import java.util.List;

/** The models available to this key and which one the app is configured to use. */
public record ModelList(String configured, List<ModelEntry> models) {}
