package com.aiengineering.embeddings.api;

import com.aiengineering.embeddings.application.EmbeddingService;
import com.aiengineering.embeddings.domain.model.BatchReport;
import com.aiengineering.embeddings.domain.model.CacheStats;
import com.aiengineering.embeddings.domain.model.Comparison;
import com.aiengineering.embeddings.domain.model.DimensionReport;
import com.aiengineering.embeddings.domain.model.Grouping;
import com.aiengineering.embeddings.domain.model.MathView;
import com.aiengineering.embeddings.domain.model.Ranking;
import com.aiengineering.embeddings.domain.model.Settings;
import com.aiengineering.embeddings.domain.model.VectorView;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Vectors and similarity over HTTP. Every text travels in a JSON body, never in the URL: URLs end up in access logs and browser history.
 * The access key, the rate limit and the error mapping (400 for bad input, 502 masked for a provider failure) come from {@code 00-lab-guards}.
 */
@RestController
public class EmbeddingController {
    public record VectorRequest(String text, String model, Integer dimensions, Boolean cache) {}
    public record CompareRequest(String a, String b, String model, Integer dimensions) {}
    public record RankRequest(String query, List<String> texts, String measure, String model, Integer dimensions) {}
    public record BatchRequest(List<String> texts, String model) {}
    public record DimensionsRequest(String query, List<String> texts, List<Integer> sizes, String model) {}
    public record GroupsRequest(List<String> texts, Double threshold, String model) {}
    public record MathRequest(List<Double> a, List<Double> b) {}

    private final EmbeddingService service;

    public EmbeddingController(EmbeddingService service) {
        this.service = service;
    }

    @PostMapping("/vector")
    public VectorView vector(@RequestBody VectorRequest r) {
        return service.vector(r.text(), r.model(), r.dimensions(), r.cache());
    }

    @PostMapping("/compare")
    public Comparison compare(@RequestBody CompareRequest r) {
        return service.compare(r.a(), r.b(), r.model(), r.dimensions());
    }

    @PostMapping("/rank")
    public Ranking rank(@RequestBody RankRequest r) {
        return service.rank(r.query(), r.texts(), r.measure(), r.model(), r.dimensions());
    }

    @PostMapping("/batch")
    public BatchReport batch(@RequestBody BatchRequest r) {
        return service.batch(r.texts(), r.model());
    }

    @PostMapping("/dimensions")
    public DimensionReport dimensions(@RequestBody DimensionsRequest r) {
        return service.dimensions(r.query(), r.texts(), r.sizes(), r.model());
    }

    @PostMapping("/groups")
    public Grouping groups(@RequestBody GroupsRequest r) {
        return service.groups(r.texts(), r.threshold(), r.model());
    }

    /** Free: no model call. */
    @PostMapping("/math")
    public MathView math(@RequestBody MathRequest r) {
        return service.math(r.a(), r.b());
    }

    @GetMapping("/cache")
    public CacheStats cache() {
        return service.cacheStats();
    }

    @DeleteMapping("/cache")
    public CacheStats clearCache() {
        return service.clearCache();
    }

    @GetMapping("/settings")
    public Settings settings() {
        return service.settings();
    }
}
