package com.aiengineering.rag_basics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * HTTP surface of the RAG service.
 *
 * <ul>
 *   <li><b>What</b>: POST /documents/text, POST /documents (file), GET /search, GET /ask.</li>
 *   <li><b>Why</b>: separates transport concerns (validation, auth) from RAG logic.</li>
 *   <li><b>When</b>: used by your UI or other services.</li>
 *   <li><b>Where</b>: port 8086.</li>
 *   <li><b>Who</b>: production: authenticate callers; limit upload size and file types.</li>
 *   <li><b>Which</b>: answers include sources so users can verify.</li>
 *   <li><b>How</b>: delegates to {@link DocumentIngestionService} and {@link RagQueryService}.</li>
 * </ul>
 */
@RestController
public class RagController {
    private static final Logger log = LoggerFactory.getLogger(RagController.class);


    public record TextDoc(String source, String text) {}

    private final DocumentIngestionService ingestion;
    private final RagQueryService query;

    public RagController(DocumentIngestionService ingestion, RagQueryService query) {
        this.ingestion = ingestion;
        this.query = query;
    }

    @PostMapping("/documents/text")
    public Map<String, Object> addText(@RequestBody TextDoc d) {
        require(d.text() != null && d.text().length() <= 50_000, "text required, max 50k chars");
        log.debug("add text document source={} ({} chars) -> ingestion pipeline", d.source(), d.text().length());
        return Map.of("source", d.source(), "chunks", ingestion.ingestText(d.source(), d.text()));
    }

    @PostMapping(value = "/documents", consumes = "multipart/form-data")
    public Map<String, Object> addFile(@RequestParam("file") MultipartFile file) {
        require(file.getSize() <= 5 * 1024 * 1024, "file too large (max 5MB)");
        String name = String.valueOf(file.getOriginalFilename());
        return Map.of("source", name, "chunks", ingestion.ingest(file.getResource(), name));
    }

    @GetMapping("/search")
    public List<Map<String, Object>> search(@RequestParam String q, @RequestParam(defaultValue = "4") int k,
                                            @RequestParam(defaultValue = "0.2") double threshold) {
        int topK = Math.max(1, Math.min(k, 10));
        double min = Math.max(0.0, Math.min(threshold, 1.0));
        log.debug("retrieval-only search (no LLM call): k={} threshold={}", topK, min);
        return query.search(q, topK, min).stream()
                .map(d -> Map.<String, Object>of("text", d.getText(), "source", String.valueOf(d.getMetadata().get("source")),
                        "score", d.getScore() == null ? 0.0 : d.getScore()))
                .toList();
    }

    @GetMapping("/ask")
    public RagQueryService.Answer ask(@RequestParam String q, @RequestParam(defaultValue = "4") int k,
                                      @RequestParam(defaultValue = "0.2") double threshold) {
        // Clamp both knobs: callers are untrusted, and k also drives cost (more chunks = more input tokens).
        return query.answer(q, Math.max(1, Math.min(k, 10)), Math.max(0.0, Math.min(threshold, 1.0)));
    }

    private static void require(boolean ok, String msg) { if (!ok) throw new IllegalArgumentException(msg); }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public String bad(IllegalArgumentException e) { return e.getMessage(); }
}
