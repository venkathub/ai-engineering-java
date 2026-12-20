package com.aiengineering.rag_basics.infrastructure.vectorstore;

import com.aiengineering.rag_basics.domain.model.DocumentInfo;
import com.aiengineering.rag_basics.domain.model.Scored;
import com.aiengineering.rag_basics.domain.model.StoredChunk;
import com.aiengineering.rag_basics.domain.port.ChunkStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * <b>Adapter</b>: chunks in this JVM, through Spring AI's {@code SimpleVectorStore} (a map of vectors, compared one by one).
 * <ul>
 *   <li><b>Why it exists</b>: no Docker and no database, so the module can be tried and tested anywhere. Everything is lost on restart.</li>
 *   <li><b>The same search</b> as pgvector, done in Java: embed the question, cosine against every stored vector, sort. Fine for hundreds
 *       of chunks; a database index is what makes it work for millions.</li>
 *   <li><b>The side list</b>: {@code SimpleVectorStore} cannot list what it holds, so this class remembers which chunks it added. A chunk is
 *       put on the list only after its vector is stored, and an add that fails half-way is undone, so the two cannot drift apart.</li>
 *   <li><b>One embedding call per chunk</b>: unlike pgvector, which sends all the chunks of a document in one request.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "app.rag.store", havingValue = "memory")
public class InMemoryChunkStore implements ChunkStore {
    private final VectorStore vectors;
    private final Map<String, StoredChunk> held = new LinkedHashMap<>();

    public InMemoryChunkStore(VectorStore vectors) {
        this.vectors = vectors;
    }

    @Override
    public String name() {
        return "memory";
    }

    @Override
    public void add(List<StoredChunk> chunks) {
        // SimpleVectorStore embeds and stores one chunk at a time. If the model fails on chunk 20 of 50, the first 19 are already in:
        // they are taken out again, so a failed add leaves nothing behind that the side list does not know about.
        try {
            vectors.add(chunks.stream().map(ChunkDocuments::toDocument).toList());
        } catch (RuntimeException failed) {
            vectors.delete(chunks.stream().map(StoredChunk::id).toList());
            throw failed;
        }
        synchronized (held) {
            for (StoredChunk c : chunks) held.put(c.id(), c);
        }
    }

    @Override
    public List<Scored> nearest(String question, int k) {
        return ChunkDocuments.nearest(vectors, question, k);
    }

    @Override
    public List<DocumentInfo> documents() {
        Map<String, int[]> totals = new TreeMap<>();
        synchronized (held) {
            for (StoredChunk c : held.values()) {
                int[] t = totals.computeIfAbsent(c.source(), s -> new int[2]);
                t[0]++;
                t[1] += c.text().length();
            }
        }
        List<DocumentInfo> all = new ArrayList<>();
        totals.forEach((source, t) -> all.add(new DocumentInfo(source, t[0], t[1])));
        return all;
    }

    @Override
    public List<StoredChunk> chunks(String source) {
        synchronized (held) {
            return held.values().stream().filter(c -> c.source().equals(source)).sorted(Comparator.comparingInt(StoredChunk::index)).toList();
        }
    }

    @Override
    public void remove(List<String> ids) {
        if (ids.isEmpty()) return;
        vectors.delete(ids);
        synchronized (held) {
            ids.forEach(held::remove);
        }
    }
}
