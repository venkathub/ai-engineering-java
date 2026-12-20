package com.aiengineering.rag_basics.infrastructure.vectorstore;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * With {@code app.rag.store=memory} this defines the {@link VectorStore} bean. Spring AI's pgvector auto-configuration is switched off for
 * that value ({@code spring.ai.vectorstore.type} in application.yml follows {@code app.rag.store}), so the app starts without a database.
 */
@Configuration
@ConditionalOnProperty(name = "app.rag.store", havingValue = "memory")
public class InMemoryVectorStoreConfig {
    @Bean
    VectorStore vectorStore(EmbeddingModel embeddingModel) {
        return SimpleVectorStore.builder(embeddingModel).build();
    }
}
