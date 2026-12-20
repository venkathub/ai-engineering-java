package com.aiengineering.embeddings.application;

import com.aiengineering.embeddings.domain.model.CacheStats;
import com.aiengineering.embeddings.domain.model.EmbedOptions;
import com.aiengineering.embeddings.domain.model.Embedded;
import com.aiengineering.embeddings.domain.port.Embedder;
import com.aiengineering.embeddings.domain.rule.Inputs;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Embeds texts, asking the provider only for those it has not seen.
 * <ul>
 *   <li><b>Why a cache works here</b>: the same text with the same model and size always gives the same vector. So a vector, once paid for,
 *       can be reused for as long as it is kept. (A chat answer cannot: it differs from call to call.)</li>
 *   <li><b>The key</b> is model + size + text. Leave the model out and a vector from one model would be handed back for another: same text,
 *       different space, comparisons that mean nothing.</li>
 *   <li><b>One request for all misses</b>: the texts not in the cache go to the provider together. In the journal a full hit shows
 *       {@code CachedEmbedder.embed} with no provider line under it.</li>
 *   <li><b>Bounded</b>: the least recently used entry is dropped at the limit. An unbounded cache is a memory leak with a nicer name.
 *       A dropped text costs again the next time, and so does the same new text asked for by two requests at the same moment.</li>
 *   <li><b>In production</b> this lives in a shared store (Redis, or the vector column itself), so it survives restarts and serves all
 *       instances. Here it is a map in this JVM.</li>
 * </ul>
 */
@Component
public class CachedEmbedder {
    private final Embedder embedder;
    private final EmbeddingDefaults defaults;
    private final int maxEntries;
    private final Map<String, float[]> cache;
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();

    public CachedEmbedder(Embedder embedder, EmbeddingDefaults defaults) {
        this.embedder = embedder;
        this.defaults = defaults;
        this.maxEntries = defaults.cacheMaxEntries();
        this.cache = new LinkedHashMap<>(64, 0.75f, true) {   // access order: reading an entry makes it the youngest
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, float[]> eldest) {
                return size() > maxEntries;
            }
        };
    }

    /**
     * The one way from the use cases to the model. With {@code useCache} false every text goes to the provider and nothing is remembered.
     * Either way the returned vectors are checked (one per text, each of the expected size) before they are used or kept.
     */
    public Embedded embed(List<String> texts, EmbedOptions options, boolean useCache) {
        int size = defaults.size(options);
        if (!useCache || maxEntries == 0) {
            Embedded direct = embedder.embed(texts, options);
            Inputs.returned(direct.vectors(), texts.size(), size, options.model());
            return direct;
        }

        Map<String, float[]> known = new LinkedHashMap<>();
        Set<String> missing = new LinkedHashSet<>();   // a text sent twice in one request is paid for once
        synchronized (cache) {
            for (String text : texts) {
                float[] v = cache.get(key(options, text));
                if (v != null) known.put(text, v); else missing.add(text);
            }
        }
        int cacheHits = 0;
        for (String text : texts) if (known.containsKey(text)) cacheHits++;

        int tokens = 0, calls = 0;
        if (!missing.isEmpty()) {
            List<String> ask = List.copyOf(missing);
            Embedded fresh = embedder.embed(ask, options);   // the provider failing here fails the request; nothing half-done is cached
            Inputs.returned(fresh.vectors(), ask.size(), size, options.model());
            synchronized (cache) {
                for (int i = 0; i < ask.size(); i++) {
                    known.put(ask.get(i), fresh.vectors().get(i));
                    cache.put(key(options, ask.get(i)), fresh.vectors().get(i));
                }
            }
            tokens = fresh.inputTokens();
            calls = fresh.providerCalls();
        }
        // Counted only now, so a failed provider call leaves the figures as they were. A miss is a text that was really sent.
        synchronized (cache) {
            hits.addAndGet(cacheHits);
            misses.addAndGet(missing.size());
        }
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (String text : texts) vectors.add(known.get(text));
        return new Embedded(vectors, options.model(), size, tokens, calls, cacheHits);
    }

    public CacheStats stats() {
        synchronized (cache) {
            return new CacheStats(cache.size(), maxEntries, hits.get(), misses.get());
        }
    }

    /** Empties the cache and its counters. Returns how many vectors were dropped. */
    public int clear() {
        synchronized (cache) {
            int n = cache.size();
            cache.clear();
            hits.set(0);
            misses.set(0);
            return n;
        }
    }

    private static String key(EmbedOptions options, String text) {
        return options.model() + '|' + (options.dimensions() == null ? "full" : options.dimensions()) + '|' + text;
    }
}
