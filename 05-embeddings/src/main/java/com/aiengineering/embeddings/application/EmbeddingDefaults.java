package com.aiengineering.embeddings.application;

import com.aiengineering.embeddings.domain.model.EmbedOptions;
import com.aiengineering.embeddings.domain.rule.Inputs;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The module's settings, read once at start-up and checked there, so a typo in {@code application.yml} stops the app instead of surfacing
 * on some later request. Final on purpose: it holds no behaviour worth a journal line.
 */
@Component
public final class EmbeddingDefaults {
    private final String model;
    private final Map<String, Integer> models;
    private final int cacheMaxEntries;
    private final int maxIndexes;
    private final int maxItemsPerIndex;

    public EmbeddingDefaults(@Value("${app.embeddings.model:text-embedding-3-small}") String model,
                             @Value("${app.embeddings.models:text-embedding-3-small:1536,text-embedding-3-large:3072}") String models,
                             @Value("${app.embeddings.cache-max-entries:1000}") int cacheMaxEntries,
                             @Value("${app.embeddings.max-indexes:20}") int maxIndexes,
                             @Value("${app.embeddings.max-items-per-index:500}") int maxItemsPerIndex) {
        Map<String, Integer> parsed = new LinkedHashMap<>();
        for (String entry : models.split(",")) {
            String[] parts = entry.strip().split(":");
            if (parts.length != 2) throw new IllegalStateException("app.embeddings.models must look like name:dimensions,name:dimensions but was: " + models);
            parsed.put(parts[0].strip(), Integer.parseInt(parts[1].strip()));
        }
        if (!parsed.containsKey(model)) throw new IllegalStateException("app.embeddings.model (" + model + ") is not listed in app.embeddings.models.");
        if (cacheMaxEntries < 0 || maxIndexes < 1 || maxItemsPerIndex < 1) throw new IllegalStateException("app.embeddings limits must be positive.");
        this.model = model;
        this.models = Collections.unmodifiableMap(parsed);
        this.cacheMaxEntries = cacheMaxEntries;
        this.maxIndexes = maxIndexes;
        this.maxItemsPerIndex = maxItemsPerIndex;
    }

    /**
     * The model and size a request really uses. Only listed models are accepted: the caller's text must never choose what the server pays for.
     * A size equal to the model's own is stored as "no size given", so both spellings share one cache entry.
     */
    public EmbedOptions options(String requestedModel, Integer requestedDimensions) {
        String m = requestedModel == null || requestedModel.isBlank() ? model : requestedModel.strip();
        Integer max = models.get(m);
        if (max == null) throw new IllegalArgumentException("Model must be one of " + models.keySet() + ".");
        return new EmbedOptions(m, Inputs.dimensions(requestedDimensions, max));
    }

    /** The model's own vector size. */
    public int fullDimensions(String modelName) { return models.get(modelName); }

    public String model() { return model; }
    public Map<String, Integer> models() { return models; }
    public int cacheMaxEntries() { return cacheMaxEntries; }
    public int maxIndexes() { return maxIndexes; }
    public int maxItemsPerIndex() { return maxItemsPerIndex; }
}
