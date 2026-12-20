package com.aiengineering.rag_advanced;

import com.aiengineering.rag_advanced.application.IngestionService;
import com.aiengineering.rag_advanced.application.RagDefaults;
import com.aiengineering.rag_advanced.application.RagService;
import com.aiengineering.rag_advanced.domain.model.Retrieval;
import com.aiengineering.rag_advanced.domain.model.SearchMode;
import com.aiengineering.rag_advanced.domain.port.ChunkStore;
import com.aiengineering.rag_advanced.infrastructure.vectorstore.PgVectorChunkStore;
import com.aiengineering.rag_advanced.support.FakeEmbeddingModel;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.openai.autoconfigure.OpenAiEmbeddingProperties;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Starts the whole application against a Postgres with pgvector in Docker. The other tests wire the classes by hand, so only this one
 * proves that {@code application.yml}, the property names and Spring AI's auto-configuration fit together, and that the table Spring AI
 * creates from those properties is one this module's SQL can search. The keys are placeholders, the embeddings are the fake ones, and no
 * chat model is called. Skipped when Docker is not available.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"spring.ai.openai.api-key=test-key", "spring.ai.anthropic.api-key=test-key"})
class ApplicationStartsTest {
    @Container
    static PostgreSQLContainer pg = new PostgreSQLContainer(DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", pg::getJdbcUrl);
        r.add("spring.datasource.username", pg::getUsername);
        r.add("spring.datasource.password", pg::getPassword);
    }

    @TestConfiguration
    static class Fakes {
        @Bean
        @Primary
        EmbeddingModel fakeEmbeddings() {
            return new FakeEmbeddingModel();
        }
    }

    @Autowired
    ChunkStore store;
    @Autowired
    RagDefaults defaults;
    @Autowired
    IngestionService ingestion;
    @Autowired
    RagService rag;
    @Autowired
    OpenAiEmbeddingProperties embedding;

    @Test
    void theSettingsComeFromApplicationYml() {
        assertThat(store).isInstanceOf(PgVectorChunkStore.class);
        assertThat(defaults.candidates()).isEqualTo(8);
        assertThat(defaults.threshold()).isEqualTo(0.22);
        assertThat(embedding.getMetadataMode()).as("only the chunk text is embedded").isEqualTo(MetadataMode.NONE);
        assertThat(rag.settings().store()).isEqualTo("pgvector");
    }

    @Test
    void theSampleIsStoredAndSearchedInTheTableSpringAiCreated() {
        assertThat(ingestion.ingestSample()).hasSize(7);
        assertThat(ingestion.documents("northwind")).hasSize(6);
        Retrieval hybrid = rag.search(rag.options("northwind", null, "How much is NW-3717?", null, SearchMode.HYBRID.wire(), null, null, null, null, 0.1));
        assertThat(hybrid.candidates().get(0).section()).isEqualTo("Spare part NW-3717");
        assertThat(hybrid.candidates().get(0).keywordRank()).isEqualTo(1);
        assertThat(hybrid.steps()).extracting(s -> s.name()).containsExactly("search", "fuse", "select");
        Retrieval globex = rag.search(rag.options("globex", null, "How many days do I have to return an item for a refund?", null, "hybrid", null, null, null, null, 0.1));
        assertThat(globex.candidates().get(0).text()).contains("14 days");
        assertThat(globex.candidates()).allSatisfy(c -> assertThat(c.text()).doesNotContain("45 days"));
        assertThat(ingestion.delete("globex", "returns-and-shipping").removedChunks()).isEqualTo(2);
        assertThat(ingestion.documents("northwind")).as("the other tenant's document of the same name is still there").hasSize(6);
    }
}
