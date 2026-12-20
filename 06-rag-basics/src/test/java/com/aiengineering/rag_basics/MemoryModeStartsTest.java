package com.aiengineering.rag_basics;

import com.aiengineering.rag_basics.application.RagDefaults;
import com.aiengineering.rag_basics.domain.port.ChunkStore;
import com.aiengineering.rag_basics.infrastructure.vectorstore.InMemoryChunkStore;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.model.openai.autoconfigure.OpenAiEmbeddingProperties;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Starts the whole application the way {@code RAG_STORE=memory} does: no database, no Docker. The other tests wire the classes by hand,
 * so only this one proves that {@code application.yml}, the property names and the "which store" conditions fit together.
 * The keys are placeholders and no model is called.
 */
@SpringBootTest(properties = {"app.rag.store=memory", "spring.ai.openai.api-key=test-key", "spring.ai.anthropic.api-key=test-key"})
class MemoryModeStartsTest {
    @Autowired
    ChunkStore store;
    @Autowired
    VectorStore vectors;
    @Autowired
    RagDefaults defaults;
    @Autowired
    OpenAiEmbeddingProperties embedding;

    @Test
    void theInMemoryStoreIsTheOnlyStoreAndNothingNeedsADatabase() {
        assertThat(store).isInstanceOf(InMemoryChunkStore.class);
        assertThat(store.name()).isEqualTo("memory");
        assertThat(vectors).isInstanceOf(SimpleVectorStore.class);
        assertThat(store.documents()).isEmpty();
    }

    @Test
    void theSettingsComeFromApplicationYml() {
        assertThat(defaults.chunkSize()).isEqualTo(500);
        assertThat(defaults.threshold()).isEqualTo(0.22);
        assertThat(embedding.getMetadataMode()).as("only the chunk text is embedded").isEqualTo(MetadataMode.NONE);
    }
}
