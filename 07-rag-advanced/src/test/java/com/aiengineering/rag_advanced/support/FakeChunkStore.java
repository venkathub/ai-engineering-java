package com.aiengineering.rag_advanced.support;

import com.aiengineering.rag_advanced.domain.model.DocumentInfo;
import com.aiengineering.rag_advanced.domain.model.Scored;
import com.aiengineering.rag_advanced.domain.model.StoredChunk;
import com.aiengineering.rag_advanced.domain.port.ChunkStore;
import org.springframework.ai.embedding.EmbeddingRequest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The store without a database, for tests of everything above it. It keeps the port's promises (tenant on every read, best first,
 * nothing that scores 0) with the simplest means: cosine over the fake embeddings, and "how many of the query's words are in the text"
 * for the keyword search. The same contract test runs against this and against the real Postgres adapter, which keeps this fake honest.
 */
public class FakeChunkStore implements ChunkStore {
    /** Set to make the next remove fail once, as a database error between two writes would. */
    public RuntimeException failNextRemove;
    private static final Set<String> SMALL = Set.of("the", "a", "an", "of", "to", "is", "are", "do", "i", "you", "how", "what", "for", "in", "on", "and", "or",
            "it", "be", "can", "my", "we", "our", "your", "have", "does", "at", "by", "from", "with", "not", "that", "this", "its", "if", "me", "will");
    private final FakeEmbeddingModel embeddings;
    private final Map<String, StoredChunk> held = new LinkedHashMap<>();
    private final Map<String, float[]> vectors = new LinkedHashMap<>();

    public FakeChunkStore(FakeEmbeddingModel embeddings) {
        this.embeddings = embeddings;
    }

    @Override
    public String name() {
        return "fake";
    }

    @Override
    public void add(List<StoredChunk> chunks) {
        var response = embeddings.call(new EmbeddingRequest(chunks.stream().map(StoredChunk::text).toList(), null));   // one call for all, like pgvector
        for (int i = 0; i < chunks.size(); i++) {
            held.put(chunks.get(i).id(), chunks.get(i));
            vectors.put(chunks.get(i).id(), response.getResults().get(i).getOutput());
        }
    }

    private List<StoredChunk> visible(String tenant, String source) {
        return held.values().stream().filter(c -> c.tenant().equals(tenant) && (source == null || c.source().equals(source))).toList();
    }

    @Override
    public List<Scored> vector(String tenant, String source, String query, int k) {
        float[] q = embeddings.call(new EmbeddingRequest(List.of(query), null)).getResult().getOutput();
        return visible(tenant, source).stream().map(c -> new Scored(c, cosine(q, vectors.get(c.id())))).filter(s -> s.score() > 0)
                .sorted(Comparator.comparingDouble(Scored::score).reversed()).limit(k).toList();
    }

    @Override
    public List<Scored> keyword(String tenant, String source, String query, int k) {
        Set<String> wanted = words(query);
        List<Scored> out = new ArrayList<>();
        for (StoredChunk c : visible(tenant, source)) {
            Set<String> have = words(c.text());
            long shared = wanted.stream().filter(have::contains).count();
            if (shared > 0) out.add(new Scored(c, shared / 10.0));
        }
        out.sort(Comparator.comparingDouble(Scored::score).reversed().thenComparing(h -> h.chunk().source()).thenComparingInt(h -> h.chunk().index()));
        return out.stream().limit(k).toList();
    }

    @Override
    public List<DocumentInfo> documents(String tenant) {
        Map<String, int[]> totals = new TreeMap<>();
        for (StoredChunk c : visible(tenant, null)) {
            int[] t = totals.computeIfAbsent(c.source(), s -> new int[2]);
            t[0]++;
            t[1] += c.text().length();
        }
        List<DocumentInfo> all = new ArrayList<>();
        totals.forEach((source, t) -> all.add(new DocumentInfo(tenant, source, t[0], t[1])));
        return all;
    }

    @Override
    public List<StoredChunk> chunks(String tenant, String source) {
        return visible(tenant, source).stream().sorted(Comparator.comparingInt(StoredChunk::index)).toList();
    }

    @Override
    public void remove(List<String> ids) {
        if (failNextRemove != null) {
            RuntimeException once = failNextRemove;
            failNextRemove = null;
            throw once;
        }
        ids.forEach(id -> {
            held.remove(id);
            vectors.remove(id);
        });
    }

    /** Lower-case words; a code like NW-3717 stays one word. Postgres splits it into "nw" and "-3717", so there every NW- part matches; the contract pins only what both agree on. */
    static Set<String> words(String text) {
        Set<String> out = new LinkedHashSet<>();
        for (String raw : text.toLowerCase(Locale.ROOT).split("[^a-z0-9-]+")) {
            String word = raw.replaceAll("^-+|-+$", "");
            if (word.length() > 4 && word.endsWith("s")) word = word.substring(0, word.length() - 1);
            if (!word.isEmpty() && !SMALL.contains(word)) out.add(word);
        }
        return out;
    }

    private static double cosine(float[] a, float[] b) {
        double dot = 0;
        double na = 0;
        double nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : dot / Math.sqrt(na * nb);
    }
}
