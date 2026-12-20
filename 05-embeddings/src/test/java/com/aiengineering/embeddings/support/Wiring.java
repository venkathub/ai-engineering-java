package com.aiengineering.embeddings.support;

import com.aiengineering.embeddings.application.CachedEmbedder;
import com.aiengineering.embeddings.application.EmbeddingDefaults;
import com.aiengineering.embeddings.application.EmbeddingService;
import com.aiengineering.embeddings.application.IndexService;
import com.aiengineering.embeddings.domain.port.Embedder;
import com.aiengineering.embeddings.infrastructure.memory.InMemoryVectorStore;

/** Builds the real object graph around a fake embedder: models fake-small (16 dimensions) and fake-large (32), 3 indexes of 10 texts at most. */
public final class Wiring {
    public final EmbeddingDefaults defaults;
    public final CachedEmbedder cached;
    public final EmbeddingService embeddings;
    public final IndexService indexes;
    public final InMemoryVectorStore store = new InMemoryVectorStore();

    public Wiring(Embedder embedder) {
        this(embedder, 100);
    }

    public Wiring(Embedder embedder, int cacheMaxEntries) {
        defaults = new EmbeddingDefaults("fake-small", "fake-small:16, fake-large:32", cacheMaxEntries, 3, 10);
        cached = new CachedEmbedder(embedder, defaults);
        embeddings = new EmbeddingService(cached, embedder, defaults);
        indexes = new IndexService(store, cached, defaults);
    }
}
