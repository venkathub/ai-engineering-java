package com.aiengineering.rag_advanced.infrastructure;

import com.aiengineering.rag_advanced.domain.port.ChunkStore;
import com.aiengineering.rag_advanced.support.FakeChunkStore;

/** The test fake keeps the same promises as the real store, so the service tests that use it can be trusted. */
class FakeChunkStoreTest extends ChunkStoreContract {
    @Override
    protected ChunkStore store() {
        return new FakeChunkStore(embeddings);
    }
}
