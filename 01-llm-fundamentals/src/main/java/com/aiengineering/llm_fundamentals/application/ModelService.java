package com.aiengineering.llm_fundamentals.application;

import com.aiengineering.llm_fundamentals.domain.model.ModelInfo;
import com.aiengineering.llm_fundamentals.domain.model.ModelList;
import com.aiengineering.llm_fundamentals.domain.model.ModelOverview;
import com.aiengineering.llm_fundamentals.domain.port.LlmChat;
import com.aiengineering.llm_fundamentals.domain.port.ModelCatalog;
import org.springframework.stereotype.Service;

/**
 * Which model is answering and what are its limits (context window, output limit)?
 * The numbers come from the provider through the {@link ModelCatalog} port, never from constants in this code.
 */
@Service
public class ModelService {
    private final ModelCatalog catalog;
    private final LlmChat llm;

    public ModelService(ModelCatalog catalog, LlmChat llm) {
        this.catalog = catalog;
        this.llm = llm;
    }

    public ModelOverview describe() {
        ModelInfo info = catalog.info();
        return new ModelOverview(llm.activeProvider(), catalog.configuredModel(), catalog.configuredMaxTokens(),
                info.displayName(), info.maxInputTokens(), info.maxOutputTokens(), info.error());
    }

    public ModelList list() {
        return new ModelList(catalog.configuredModel(), catalog.list());
    }

    public int configuredMaxTokens() {
        return catalog.configuredMaxTokens();
    }
}
