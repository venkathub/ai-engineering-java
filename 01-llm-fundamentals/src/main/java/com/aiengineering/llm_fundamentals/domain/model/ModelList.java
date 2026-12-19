package com.aiengineering.llm_fundamentals.domain.model;

import com.aiengineering.llm.capability.ModelEntry;
import java.util.List;

/** The models available to this key and which one the app is configured to use. */
public record ModelList(String configured, List<ModelEntry> models) {}
