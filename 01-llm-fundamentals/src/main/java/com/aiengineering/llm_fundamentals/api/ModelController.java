package com.aiengineering.llm_fundamentals.api;

import com.aiengineering.llm_fundamentals.application.ModelService;
import com.aiengineering.llm_fundamentals.domain.model.ModelList;
import com.aiengineering.llm_fundamentals.domain.model.ModelOverview;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Which model answers and what are its limits? {@code /lab/model}, {@code /lab/models}, {@code /lab/config}. */
@RestController
public class ModelController {
    private final ModelService models;

    public ModelController(ModelService models) {
        this.models = models;
    }

    /** Provider, model and the limits the provider reports for it (context window). */
    @GetMapping("/lab/model")
    public ModelOverview model() {
        return models.describe();
    }

    /** The models this API key can use, plus the configured one. */
    @GetMapping("/lab/models")
    public ModelList list() {
        return models.list();
    }

    /** The configured output cap (reasoning + visible text share it). */
    @GetMapping("/lab/config")
    public Map<String, Integer> config() {
        return Map.of("maxTokens", models.configuredMaxTokens());
    }
}
