package com.aiengineering.rag_basics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Offline pipeline: files -> chunks -> vectors -> database.
 *
 * <ul>
 *   <li><b>What</b>: reads documents (PDF/Word/text via Tika) or raw text, splits, embeds and stores them.</li>
 *   <li><b>Why</b>: retrieval quality is decided here; bad chunks = bad answers no matter how good the LLM.</li>
 *   <li><b>When</b>: on upload, on a schedule, or as a batch job; re-run when documents change.</li>
 *   <li><b>Where</b>: VectorStore (pgvector) also keeps metadata (source, ACL, version).</li>
 *   <li><b>Who</b>: data/platform team operates it; record WHO may read each document in metadata (module 07).</li>
 *   <li><b>Which</b>: TokenTextSplitter defaults here; tuning chunk size is module 07's topic.</li>
 *   <li><b>How</b>: reader -> splitter -> {@code vectorStore.add}. Chunk ids are derived from source + index, so re-ingesting the same source overwrites instead of duplicating.</li>
 * </ul>
 */
@Service
public class DocumentIngestionService {
    private static final Logger log = LoggerFactory.getLogger(DocumentIngestionService.class);


    private final VectorStore vectorStore;

    public DocumentIngestionService(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    /** Ingest a file (PDF, DOCX, TXT, ...). Returns the number of chunks stored. */
    public int ingest(Resource file, String source) {
        List<Document> docs = new TikaDocumentReader(file).get();
        return store(docs, source);
    }

    /** Ingest pasted text. Returns the number of chunks stored. */
    public int ingestText(String source, String text) {
        return store(List.of(new Document(text)), source);
    }

    private int store(List<Document> docs, String source) {
        List<Document> chunks = new TokenTextSplitter().apply(docs);
        log.debug("ingest source={}: {} document(s) split into {} chunk(s); each chunk will be embedded and stored (stable ids => re-ingest overwrites)", source, docs.size(), chunks.size());
        List<Document> stable = new ArrayList<>();
        int n = 0;
        for (Document c : chunks) {
            Map<String, Object> meta = new java.util.HashMap<>(c.getMetadata());
            meta.put("source", source);
            String id = UUID.nameUUIDFromBytes((source + "#" + (++n)).getBytes(StandardCharsets.UTF_8)).toString();
            stable.add(new Document(id, c.getText(), meta));
        }
        vectorStore.add(stable);
        return stable.size();
    }
}
