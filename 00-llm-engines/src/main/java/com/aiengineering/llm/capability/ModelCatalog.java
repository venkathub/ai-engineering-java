package com.aiengineering.llm.capability;

import java.util.List;

/** <b>Port</b>: facts about models, as the provider reports them (never hard-coded). */
public interface ModelCatalog {
    String configuredModel();

    int configuredMaxTokens();

    /** Limits of the configured model. Never throws: a failed lookup is reported in {@link ModelInfo#error()}. */
    ModelInfo info();

    List<ModelEntry> list();
}
