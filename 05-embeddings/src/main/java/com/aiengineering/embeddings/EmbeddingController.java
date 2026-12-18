package com.aiengineering.embeddings;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** POST /similarity {query, corpus[]} ranks sentences by meaning; GET /embed?text= shows the raw vector summary. */
@RestController
public class EmbeddingController {

    public record SimilarityRequest(String query, List<String> corpus) {}

    private final EmbeddingExplorer explorer;
    private final org.springframework.ai.embedding.EmbeddingModel model;

    public EmbeddingController(EmbeddingExplorer explorer, org.springframework.ai.embedding.EmbeddingModel model) {
        this.explorer = explorer;
        this.model = model;
    }

    @PostMapping("/similarity")
    public List<EmbeddingExplorer.Scored> similarity(@RequestBody SimilarityRequest r) {
        if (r.corpus() == null || r.corpus().isEmpty() || r.corpus().size() > 50) {
            throw new IllegalArgumentException("corpus must have 1-50 sentences");
        }
        return explorer.rank(r.query(), r.corpus());
    }

    @GetMapping("/embed")
    public Map<String, Object> embed(@RequestParam String text) {
        float[] v = model.embed(text);
        float[] firstTen = java.util.Arrays.copyOf(v, Math.min(10, v.length));
        return Map.of("dimensions", v.length, "first10", firstTen);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.BAD_REQUEST)
    public String bad(IllegalArgumentException e) { return e.getMessage(); }
}
