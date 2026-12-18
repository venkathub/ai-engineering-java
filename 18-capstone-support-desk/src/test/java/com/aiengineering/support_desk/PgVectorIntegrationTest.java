package com.aiengineering.support_desk;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Integration test: real Postgres+pgvector in Docker, fake embeddings (no API keys, no cost).
 * <ul>
 *   <li><b>What</b>: proves the pgvector wiring (schema init, add, similarity search) works.</li>
 *   <li><b>Why</b>: catches configuration mistakes (dimensions, schema) before production.</li>
 *   <li><b>When</b>: CI and local {@code mvn test}; skipped automatically when Docker is unavailable.</li>
 * </ul>
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "app.ingest-on-startup=false")
class PgVectorIntegrationTest {

    @Container
    static PostgreSQLContainer pg = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", pg::getJdbcUrl);
        r.add("spring.datasource.username", pg::getUsername);
        r.add("spring.datasource.password", pg::getPassword);
    }

    /** Deterministic fake: puts the text length into the first dimension; same text -> same vector. */
    @TestConfiguration
    static class FakeEmbeddings {
        @Bean @Primary
        EmbeddingModel fakeEmbeddingModel() {
            return new EmbeddingModel() {
                @Override public EmbeddingResponse call(EmbeddingRequest request) {
                    List<Embedding> out = new ArrayList<>();
                    int i = 0;
                    for (String t : request.getInstructions()) out.add(new Embedding(vec(t), i++));
                    return new EmbeddingResponse(out);
                }
                @Override public float[] embed(Document document) { return vec(document.getText()); }
                @Override public int dimensions() { return 1536; }
                private float[] vec(String t) {
                    float[] v = new float[1536];
                    for (int i = 0; i < t.length(); i++) v[(t.charAt(i) * 31 + i) % 1536] += 1f;
                    return v;
                }
            };
        }
    }

    @Autowired VectorStore vectorStore;

    @Test
    void storesAndRetrievesDocuments() {
        vectorStore.add(List.of(new Document("Refunds take 5-7 business days.")));
        List<Document> hits = vectorStore.similaritySearch(SearchRequest.builder().query("Refunds take 5-7 business days.").topK(1).build());
        assertFalse(hits.isEmpty());
        assertEquals("Refunds take 5-7 business days.", hits.get(0).getText());
    }
}
