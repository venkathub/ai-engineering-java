package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.ChunkOptions;
import com.aiengineering.rag_advanced.domain.model.ChunkPreview;
import com.aiengineering.rag_advanced.domain.model.ChunkStrategy;
import com.aiengineering.rag_advanced.domain.model.DocumentInfo;
import com.aiengineering.rag_advanced.domain.model.DocumentView;
import com.aiengineering.rag_advanced.domain.model.Ingested;
import com.aiengineering.rag_advanced.domain.model.Piece;
import com.aiengineering.rag_advanced.domain.model.Removed;
import com.aiengineering.rag_advanced.domain.model.StoredChunk;
import com.aiengineering.rag_advanced.domain.port.ChunkStore;
import com.aiengineering.rag_advanced.domain.rule.Inputs;
import com.aiengineering.rag_advanced.domain.rule.TokenEstimate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The write side: text in, chunks with vectors stored, each owned by one tenant.
 * <ul>
 *   <li><b>The steps</b>: split by the chosen strategy ({@link Splitter}) → embed and store ({@link ChunkStore#add}).</li>
 *   <li><b>Preview first</b>: {@link #preview} runs the split alone, for all three strategies if you like. It costs nothing.</li>
 *   <li><b>The tenant is stored with every chunk</b>, next to its source name. A source name is unique per tenant: two tenants can
 *       each have a "returns-and-shipping", and replacing or deleting one never touches the other.</li>
 *   <li><b>Ingesting a source again replaces it</b>: new chunks first, old ones removed after, one ingest at a time.</li>
 * </ul>
 */
@Service
public class IngestionService {
    private final ChunkStore store;
    private final Splitter splitter;
    private final RagDefaults defaults;

    public IngestionService(ChunkStore store, Splitter splitter, RagDefaults defaults) {
        this.store = store;
        this.splitter = splitter;
        this.defaults = defaults;
    }

    /** No model call and nothing stored. */
    public ChunkPreview preview(String text, String strategy, Integer chunkSize, Integer overlap, Integer childSize) {
        String clean = Inputs.text(text);
        ChunkStrategy how = ChunkStrategy.parse(strategy, ChunkStrategy.HEADINGS);
        ChunkOptions options = Inputs.chunking(chunkSize, overlap, defaults.chunkSize(), defaults.overlap());
        int child = Inputs.childSize(childSize, defaults.childSize(), options.size());
        List<Piece> pieces = splitter.split(clean, how, options, child);
        int tokens = pieces.stream().mapToInt(p -> TokenEstimate.of(p.text())).sum();
        int contexts = (int) pieces.stream().map(Piece::context).distinct().count();
        return new ChunkPreview(how.wire(), options.size(), options.overlap(), child, clean.length(), tokens, contexts, pieces);
    }

    public Ingested ingestText(String tenant, String source, String text, String strategy, Integer chunkSize, Integer overlap, Integer childSize) {
        ChunkOptions options = Inputs.chunking(chunkSize, overlap, defaults.chunkSize(), defaults.overlap());
        return ingest(Inputs.tenant(tenant), Inputs.source(source), Inputs.text(text), ChunkStrategy.parse(strategy, ChunkStrategy.HEADINGS), options,
                Inputs.childSize(childSize, defaults.childSize(), options.size()));
    }

    /** The built-in documents of both sample tenants, cut at their headings. */
    public List<Ingested> ingestSample() {
        List<Ingested> done = new ArrayList<>();
        ChunkOptions options = new ChunkOptions(defaults.chunkSize(), defaults.overlap());
        SampleCorpus.documents().forEach((tenant, documents) -> documents.forEach((source, text) ->
                done.add(ingest(tenant, source, text.strip(), ChunkStrategy.HEADINGS, options, defaults.childSize()))));
        return done;
    }

    /**
     * One ingest at a time: "is this source new, is there room" and the write that follows must not interleave with another ingest.
     * The document limit is per tenant, and any plain name is a tenant in this lab, so the store as a whole is not capped here.
     * A real service knows its tenants and meters each one.
     */
    private synchronized Ingested ingest(String tenant, String source, String text, ChunkStrategy strategy, ChunkOptions options, int childSize) {
        List<Piece> pieces = splitter.split(text, strategy, options, childSize);
        if (pieces.isEmpty()) throw new IllegalArgumentException("The text has headings but nothing under them.");
        if (pieces.size() > defaults.maxChunksPerDocument()) {
            throw new IllegalArgumentException("This text makes " + pieces.size() + " chunks; a document is limited to " + defaults.maxChunksPerDocument()
                    + ". Use larger sizes or split the document.");
        }
        List<StoredChunk> old = store.chunks(tenant, source);
        if (old.isEmpty() && store.documents(tenant).size() >= defaults.maxDocuments()) {
            throw new IllegalArgumentException("This tenant holds " + defaults.maxDocuments() + " documents, which is the limit. Delete one first.");
        }
        List<StoredChunk> fresh = pieces.stream()
                .map(p -> new StoredChunk(UUID.randomUUID().toString(), tenant, source, p.index(), p.section(), p.text(), p.context())).toList();
        store.add(fresh);   // embedding happens in here; if it fails, the old version below is untouched
        if (!old.isEmpty()) {
            try {
                store.remove(old.stream().map(StoredChunk::id).toList());
            } catch (RuntimeException failed) {
                store.remove(fresh.stream().map(StoredChunk::id).toList());   // do not leave two versions of the document searchable
                throw failed;
            }
        }
        return new Ingested(tenant, source, strategy.wire(), text.length(), fresh.size(), old.size());
    }

    public List<DocumentInfo> documents(String tenant) {
        return store.documents(Inputs.tenant(tenant));
    }

    /** A source the tenant does not have is shown as a document with no chunks, not as an error: it also does not reveal whether another tenant has it. */
    public DocumentView document(String tenant, String source) {
        List<StoredChunk> chunks = store.chunks(Inputs.tenant(tenant), Inputs.source(source));
        return new DocumentView(tenant, source, chunks.stream().mapToInt(c -> c.text().length()).sum(), chunks);
    }

    /** Shares the lock with ingest: a delete between its two writes would remove the new version and leave the caller told it was stored. */
    public synchronized Removed delete(String tenant, String source) {
        List<StoredChunk> chunks = store.chunks(Inputs.tenant(tenant), Inputs.source(source));
        if (!chunks.isEmpty()) store.remove(chunks.stream().map(StoredChunk::id).toList());
        return new Removed(tenant, source, chunks.size());
    }
}
