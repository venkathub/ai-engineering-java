package com.aiengineering.rag_advanced;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Playground endpoints: /chunk, /documents, /search, /rerank, /expand. */
@RestController
public class AdvancedRagController {

    public record ChunkRequest(String text, Integer size, Integer overlap) {}
    public record DocRequest(String tenant, String source, String text) {}
    public record ExpandRequest(String question, List<String> history) {}

    private final FixedSizeChunkingPolicy chunker;
    private final AccessControlledRetriever retriever;
    private final RerankingService reranker;
    private final QueryTransformPipeline transformer;

    public AdvancedRagController(FixedSizeChunkingPolicy chunker, AccessControlledRetriever retriever,
                                 RerankingService reranker, QueryTransformPipeline transformer) {
        this.chunker = chunker;
        this.retriever = retriever;
        this.reranker = reranker;
        this.transformer = transformer;
    }

    /** Pure Java, no API cost: see how size/overlap change the pieces. */
    @PostMapping("/chunk")
    public List<String> chunk(@RequestBody ChunkRequest r) {
        return chunker.split(r.text(), r.size() == null ? 120 : r.size(), r.overlap() == null ? 20 : r.overlap());
    }

    @PostMapping("/documents")
    public Map<String, Object> add(@RequestBody DocRequest r) {
        return Map.of("chunks", retriever.add(r.tenant(), r.source(), r.text()));
    }

    @GetMapping("/search")
    public List<Map<String, Object>> search(@RequestParam String q, @RequestParam String tenant, @RequestParam(defaultValue = "4") int k) {
        return retriever.retrieve(q, tenant, Math.min(k, 10)).stream()
                .map(d -> Map.<String, Object>of("text", d.getText(), "tenant", d.getMetadata().get("tenant"))).toList();
    }

    @GetMapping("/rerank")
    public List<RerankingService.Ranked> rerank(@RequestParam String q, @RequestParam String tenant) {
        return reranker.rerank(q, retriever.retrieve(q, tenant, 8), 3);
    }

    @PostMapping("/expand")
    public List<String> expand(@RequestBody ExpandRequest r) { return transformer.transform(r.question(), r.history()); }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public String bad(IllegalArgumentException e) { return e.getMessage(); }
}
