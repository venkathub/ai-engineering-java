package com.aiengineering.rag_basics.infrastructure;

import com.aiengineering.rag_basics.domain.port.ChunkStore;
import com.aiengineering.rag_basics.infrastructure.vectorstore.InMemoryChunkStore;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.SimpleVectorStore;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryChunkStoreTest extends ChunkStoreContract {
    @Override
    protected ChunkStore store() {
        return new InMemoryChunkStore(SimpleVectorStore.builder(embeddings).build());
    }

    @Test
    void itSaysWhatItIs() {
        assertThat(store().name()).isEqualTo("memory");
    }
}
