package com.aiengineering.embeddings.application;

import com.aiengineering.embeddings.domain.model.Added;
import com.aiengineering.embeddings.domain.model.EmbedOptions;
import com.aiengineering.embeddings.domain.model.Embedded;
import com.aiengineering.embeddings.domain.model.Entry;
import com.aiengineering.embeddings.domain.model.Hit;
import com.aiengineering.embeddings.domain.model.IndexContent;
import com.aiengineering.embeddings.domain.model.IndexInfo;
import com.aiengineering.embeddings.domain.model.Removed;
import com.aiengineering.embeddings.domain.model.SearchResult;
import com.aiengineering.embeddings.domain.port.VectorStore;
import com.aiengineering.embeddings.domain.rule.Inputs;
import com.aiengineering.embeddings.domain.rule.NearestNeighbours;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

/**
 * A vector index by hand: store texts with their vectors, then find the stored texts closest to a query.
 * <ul>
 *   <li><b>Two moments</b>: INDEXING (embed the texts once, store the vectors) and QUERYING (embed only the question, compare). The texts
 *       are paid for once; every search pays only for its short query. This split is the whole reason vector search is affordable.</li>
 *   <li><b>One model per index</b>: the query must be embedded with the model and size the stored vectors were made with. A different model
 *       is a different space, and the numbers would be meaningless (or, with a different size, impossible to compute). So an index
 *       remembers its model, searches with it, and refuses texts embedded any other way. Changing the model means re-indexing everything.</li>
 *   <li><b>What is missing compared with a database</b>: persistence, an index structure for speed, filters, updates. Module 06 uses
 *       pgvector for those. This one lives in memory and compares the query with every stored vector.</li>
 *   <li>The indexes here are shared by all callers of this lab app; there is no per-user separation (module 07 covers access control).</li>
 * </ul>
 */
@Service
public class IndexService {
    private final VectorStore store;
    private final CachedEmbedder cached;
    private final EmbeddingDefaults defaults;

    public IndexService(VectorStore store, CachedEmbedder cached, EmbeddingDefaults defaults) {
        this.store = store;
        this.cached = cached;
        this.defaults = defaults;
    }

    /** Indexing: one embedding call for all new texts. Texts the index already holds are skipped and cost nothing. */
    public Added add(String name, List<String> texts, String model, Integer dimensions) {
        String index = Inputs.name(name);
        List<String> clean = List.copyOf(new LinkedHashSet<>(Inputs.texts(texts, 1, Inputs.TEXTS_MAX)));
        Optional<IndexInfo> existing = store.info(index);
        // Asked for another model than the index was built with: say so before anything else, whatever size was or was not named.
        if (existing.isPresent() && !blank(model) && !existing.get().model().equals(model.strip())) throw otherSpace(existing.get());
        // Naming no model or size means "the index's own" once it exists, and the configured default before that.
        String wantedModel = existing.isPresent() ? existing.get().model() : model;
        Integer wantedSize = dimensions;
        if (existing.isPresent() && dimensions == null) wantedSize = existing.get().dimensions();
        EmbedOptions options = defaults.options(wantedModel, wantedSize);
        int size = defaults.size(options);
        if (existing.isPresent() && existing.get().dimensions() != size) throw otherSpace(existing.get());
        if (existing.isEmpty() && store.list().size() >= defaults.maxIndexes()) {
            throw new IllegalArgumentException("At most " + defaults.maxIndexes() + " indexes can exist. Delete one first.");
        }
        List<String> known = store.entries(index).stream().map(Entry::text).toList();
        List<String> fresh = clean.stream().filter(t -> !known.contains(t)).toList();
        if (known.size() + fresh.size() > defaults.maxItemsPerIndex()) {
            throw new IllegalArgumentException("An index holds at most " + defaults.maxItemsPerIndex() + " texts.");
        }
        int tokens = 0, hits = 0, items = known.size();
        if (!fresh.isEmpty()) {
            Embedded e = cached.embed(fresh, options, true);
            items = store.add(index, options.model(), size, fresh, e.vectors());
            tokens = e.inputTokens();
            hits = e.cacheHits();
        }
        return new Added(index, fresh.size(), clean.size() - fresh.size(), items, options.model(), size, tokens, hits);
    }

    /** Querying: embeds the query with the INDEX's model, then compares it with every stored vector. An unknown or empty index costs nothing. */
    public SearchResult search(String name, String query, Integer topK, Double minScore) {
        String index = Inputs.name(name);
        String q = Inputs.text(query, "Query");
        int k = Inputs.topK(topK);
        double min = Inputs.score(minScore, -1, "minScore");
        Optional<IndexInfo> info = store.info(index);
        if (info.isEmpty() || info.get().items() == 0) return new SearchResult(index, q, k, min, 0, List.of(), 0, 0);

        Embedded e = cached.embed(List.of(q), optionsOf(info.get()), true);
        List<Entry> entries = store.entries(index);
        List<Hit> hits = NearestNeighbours.top(e.vectors().get(0), entries, k, min);
        return new SearchResult(index, q, k, min, entries.size(), hits, e.inputTokens(), e.cacheHits());
    }

    /** Free. An unknown name is an empty index, not an error. */
    public IndexContent content(String name) {
        String index = Inputs.name(name);
        IndexInfo info = store.info(index).orElse(new IndexInfo(index, null, 0, 0, 0));
        return new IndexContent(info, store.entries(index).stream().map(Entry::text).toList());
    }

    /** Free. */
    public List<IndexInfo> list() {
        return store.list();
    }

    /** Free. Safe to repeat. */
    public Removed delete(String name) {
        String index = Inputs.name(name);
        return new Removed(index, store.delete(index));
    }

    private EmbedOptions optionsOf(IndexInfo info) {
        return new EmbedOptions(info.model(), info.dimensions() == defaults.fullDimensions(info.model()) ? null : info.dimensions());
    }

    private static IllegalArgumentException otherSpace(IndexInfo held) {
        return new IllegalArgumentException("Index '" + held.name() + "' holds vectors of " + held.model() + " with " + held.dimensions()
                + " dimensions. Vectors of another model or size cannot be compared with them: delete the index and add everything again.");
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
