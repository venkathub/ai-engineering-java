package com.aiengineering.embeddings.api;

import com.aiengineering.embeddings.application.IndexService;
import com.aiengineering.embeddings.domain.model.Added;
import com.aiengineering.embeddings.domain.model.IndexContent;
import com.aiengineering.embeddings.domain.model.IndexInfo;
import com.aiengineering.embeddings.domain.model.Removed;
import com.aiengineering.embeddings.domain.model.SearchResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The in-memory vector index over HTTP: add texts (indexing), search (querying), look, delete. */
@RestController
public class IndexController {
    public record AddRequest(List<String> texts, String model, Integer dimensions) {}
    public record SearchRequest(String query, Integer topK, Double minScore) {}

    private final IndexService service;

    public IndexController(IndexService service) {
        this.service = service;
    }

    @PostMapping("/index/{name}/items")
    public Added add(@PathVariable String name, @RequestBody AddRequest r) {
        return service.add(name, r.texts(), r.model(), r.dimensions());
    }

    @PostMapping("/index/{name}/search")
    public SearchResult search(@PathVariable String name, @RequestBody SearchRequest r) {
        return service.search(name, r.query(), r.topK(), r.minScore());
    }

    @GetMapping("/index/{name}")
    public IndexContent content(@PathVariable String name) {
        return service.content(name);
    }

    @GetMapping("/index")
    public List<IndexInfo> list() {
        return service.list();
    }

    @DeleteMapping("/index/{name}")
    public Removed delete(@PathVariable String name) {
        return service.delete(name);
    }
}
