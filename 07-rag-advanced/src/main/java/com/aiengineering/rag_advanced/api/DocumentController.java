package com.aiengineering.rag_advanced.api;

import com.aiengineering.rag_advanced.application.IngestionService;
import com.aiengineering.rag_advanced.domain.model.ChunkPreview;
import com.aiengineering.rag_advanced.domain.model.DocumentInfo;
import com.aiengineering.rag_advanced.domain.model.DocumentView;
import com.aiengineering.rag_advanced.domain.model.Ingested;
import com.aiengineering.rag_advanced.domain.model.Removed;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The ingestion side over HTTP: preview a split, add a document or the built-in samples, list, show and delete.
 * Every read and write names its tenant. In this lab the caller sends it; a real service takes it from the signed-in user.
 */
@RestController
public class DocumentController {
    public record PreviewRequest(String text, String strategy, Integer chunkSize, Integer overlap, Integer childSize) {}
    public record TextRequest(String tenant, String source, String text, String strategy, Integer chunkSize, Integer overlap, Integer childSize) {}

    private final IngestionService ingestion;

    public DocumentController(IngestionService ingestion) {
        this.ingestion = ingestion;
    }

    @PostMapping("/chunks/preview")
    public ChunkPreview preview(@RequestBody PreviewRequest r) {
        return ingestion.preview(r.text(), r.strategy(), r.chunkSize(), r.overlap(), r.childSize());
    }

    @PostMapping("/documents")
    public Ingested addText(@RequestBody TextRequest r) {
        return ingestion.ingestText(r.tenant(), r.source(), r.text(), r.strategy(), r.chunkSize(), r.overlap(), r.childSize());
    }

    @PostMapping("/documents/sample")
    public List<Ingested> addSample() {
        return ingestion.ingestSample();
    }

    @GetMapping("/documents")
    public List<DocumentInfo> list(@RequestParam(required = false) String tenant) {
        return ingestion.documents(tenant);
    }

    @GetMapping("/documents/{source}")
    public DocumentView show(@PathVariable String source, @RequestParam(required = false) String tenant) {
        return ingestion.document(tenant, source);
    }

    @DeleteMapping("/documents/{source}")
    public Removed delete(@PathVariable String source, @RequestParam(required = false) String tenant) {
        return ingestion.delete(tenant, source);
    }
}
