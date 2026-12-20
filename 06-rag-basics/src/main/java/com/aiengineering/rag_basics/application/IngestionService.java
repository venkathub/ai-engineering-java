package com.aiengineering.rag_basics.application;

import com.aiengineering.rag_basics.domain.model.Chunk;
import com.aiengineering.rag_basics.domain.model.ChunkOptions;
import com.aiengineering.rag_basics.domain.model.ChunkPreview;
import com.aiengineering.rag_basics.domain.model.DocumentInfo;
import com.aiengineering.rag_basics.domain.model.DocumentView;
import com.aiengineering.rag_basics.domain.model.Ingested;
import com.aiengineering.rag_basics.domain.model.Removed;
import com.aiengineering.rag_basics.domain.model.StoredChunk;
import com.aiengineering.rag_basics.domain.port.ChunkStore;
import com.aiengineering.rag_basics.domain.port.TextExtractor;
import com.aiengineering.rag_basics.domain.rule.Inputs;
import com.aiengineering.rag_basics.domain.rule.TokenEstimate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The write side of RAG: text in, chunks with vectors stored. Answer quality is decided here: a chunk that was cut badly or never stored
 * cannot be retrieved, however good the model is.
 * <ul>
 *   <li><b>The steps</b>: read (a file becomes text) → split ({@link Splitter}) → embed and store ({@link ChunkStore#add}). Each is its own
 *       line in the API journal.</li>
 *   <li><b>Preview first</b>: {@link #preview} runs the split alone. It costs nothing, so chunk size and overlap can be tried before a
 *       single embedding is paid for.</li>
 *   <li><b>Ingesting a source again replaces it</b>: the new chunks are stored first and the old ones removed after. If embedding fails,
 *       the old version is still complete. For a moment both versions exist; a question asked in that moment can retrieve either.</li>
 *   <li><b>One ingest at a time</b>: two requests for the same source would otherwise both see the old version, both add theirs, and
 *       leave the source holding two copies. Simple and enough here; a busy service would lock per source or use a database transaction.</li>
 *   <li><b>Limits</b>: the number of documents and of chunks per document is capped, because every chunk is one embedding to pay for
 *       and one row to search.</li>
 * </ul>
 */
@Service
public class IngestionService {
    private final ChunkStore store;
    private final TextExtractor extractor;
    private final RagDefaults defaults;
    private final Splitter splitter;

    public IngestionService(ChunkStore store, TextExtractor extractor, Splitter splitter, RagDefaults defaults) {
        this.splitter = splitter;
        this.store = store;
        this.extractor = extractor;
        this.defaults = defaults;
    }

    /** No model call and nothing stored. */
    public ChunkPreview preview(String text, Integer chunkSize, Integer overlap) {
        String clean = Inputs.text(text);
        ChunkOptions options = Inputs.chunking(chunkSize, overlap, defaults.chunkSize(), defaults.overlap());
        List<Chunk> chunks = splitter.split(clean, options);
        int tokens = chunks.stream().mapToInt(c -> TokenEstimate.of(c.text())).sum();
        return new ChunkPreview(options.size(), options.overlap(), clean.length(), tokens, chunks);
    }

    public Ingested ingestText(String source, String text, Integer chunkSize, Integer overlap) {
        return ingest(Inputs.source(source), Inputs.text(text), Inputs.chunking(chunkSize, overlap, defaults.chunkSize(), defaults.overlap()));
    }

    /** The file name is checked before the content is parsed; the source name is made from the file name. */
    public Ingested ingestFile(String filename, byte[] content, Integer chunkSize, Integer overlap) {
        Inputs.fileType(filename);
        String source = Inputs.sourceFromFilename(filename);
        ChunkOptions options = Inputs.chunking(chunkSize, overlap, defaults.chunkSize(), defaults.overlap());
        if (content == null || content.length == 0) throw new IllegalArgumentException("The file is empty.");
        return ingest(source, Inputs.extractedText(extractor.extract(content, filename)), options);
    }

    /** The built-in documents, with the default chunking. */
    public List<Ingested> ingestSample() {
        List<Ingested> done = new ArrayList<>();
        ChunkOptions options = new ChunkOptions(defaults.chunkSize(), defaults.overlap());
        SampleCorpus.documents().forEach((source, text) -> done.add(ingest(source, text.strip(), options)));
        return done;
    }

    /** One ingest at a time: "is this source new, is there room" and the write that follows must not interleave with another ingest. */
    private synchronized Ingested ingest(String source, String text, ChunkOptions options) {
        List<Chunk> pieces = splitter.split(text, options);
        if (pieces.size() > defaults.maxChunksPerDocument()) {
            throw new IllegalArgumentException("This text makes " + pieces.size() + " chunks; a document is limited to " + defaults.maxChunksPerDocument()
                    + ". Use a larger chunk size or split the document.");
        }
        List<StoredChunk> old = store.chunks(source);
        if (old.isEmpty() && store.documents().size() >= defaults.maxDocuments()) {
            throw new IllegalArgumentException("The store holds " + defaults.maxDocuments() + " documents, which is the limit. Delete one first.");
        }
        List<StoredChunk> fresh = pieces.stream().map(c -> new StoredChunk(UUID.randomUUID().toString(), source, c.index(), c.text())).toList();
        store.add(fresh);   // embedding happens in here; if it fails, the old version below is untouched
        if (!old.isEmpty()) store.remove(old.stream().map(StoredChunk::id).toList());
        return new Ingested(source, text.length(), fresh.size(), old.size(), options.size(), options.overlap());
    }

    public List<DocumentInfo> documents() {
        return store.documents();
    }

    /** A source that was never ingested is shown as a document with no chunks, not as an error. */
    public DocumentView document(String source) {
        List<StoredChunk> chunks = store.chunks(Inputs.source(source));
        return new DocumentView(source, chunks.stream().mapToInt(c -> c.text().length()).sum(), chunks);
    }

    public Removed delete(String source) {
        List<StoredChunk> chunks = store.chunks(Inputs.source(source));
        if (!chunks.isEmpty()) store.remove(chunks.stream().map(StoredChunk::id).toList());
        return new Removed(source, chunks.size());
    }
}
