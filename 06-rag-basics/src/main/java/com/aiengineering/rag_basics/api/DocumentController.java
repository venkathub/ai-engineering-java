package com.aiengineering.rag_basics.api;

import com.aiengineering.rag_basics.application.IngestionService;
import com.aiengineering.rag_basics.domain.model.ChunkPreview;
import com.aiengineering.rag_basics.domain.model.DocumentInfo;
import com.aiengineering.rag_basics.domain.model.DocumentView;
import com.aiengineering.rag_basics.domain.model.Ingested;
import com.aiengineering.rag_basics.domain.model.Removed;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * The ingestion side over HTTP: preview a split, add a document (text, file or the built-in samples), list, show and delete.
 * Every path here is guarded when an access key is set: documents are data somebody put in, and adding one costs embedding tokens.
 */
@RestController
public class DocumentController {
    public record PreviewRequest(String text, Integer chunkSize, Integer overlap) {}
    public record TextRequest(String source, String text, Integer chunkSize, Integer overlap) {}

    private final IngestionService ingestion;

    public DocumentController(IngestionService ingestion) {
        this.ingestion = ingestion;
    }

    @PostMapping("/chunks/preview")
    public ChunkPreview preview(@RequestBody PreviewRequest r) {
        return ingestion.preview(r.text(), r.chunkSize(), r.overlap());
    }

    @PostMapping("/documents")
    public Ingested addText(@RequestBody TextRequest r) {
        return ingestion.ingestText(r.source(), r.text(), r.chunkSize(), r.overlap());
    }

    @PostMapping(value = "/documents/file", consumes = "multipart/form-data")
    public Ingested addFile(@RequestParam("file") MultipartFile file, @RequestParam(required = false) Integer chunkSize,
                            @RequestParam(required = false) Integer overlap) throws IOException {
        return ingestion.ingestFile(file.getOriginalFilename(), file.getBytes(), chunkSize, overlap);
    }

    @PostMapping("/documents/sample")
    public List<Ingested> addSample() {
        return ingestion.ingestSample();
    }

    @GetMapping("/documents")
    public List<DocumentInfo> list() {
        return ingestion.documents();
    }

    @GetMapping("/documents/{source}")
    public DocumentView show(@PathVariable String source) {
        return ingestion.document(source);
    }

    @DeleteMapping("/documents/{source}")
    public Removed delete(@PathVariable String source) {
        return ingestion.delete(source);
    }
}
