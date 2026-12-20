package com.aiengineering.rag_basics.infrastructure;

import com.aiengineering.rag_basics.domain.port.ChunkStore;
import com.aiengineering.rag_basics.infrastructure.vectorstore.PgVectorChunkStore;
import com.aiengineering.rag_basics.support.FakeEmbeddingModel;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The same contract against a real Postgres with the pgvector extension, started in Docker for this test. The embeddings are still the
 * fake ones: no key and no cost. It proves what the in-memory test cannot: that Spring AI creates the table, that the SQL this adapter
 * adds reads its metadata column correctly, and that scores come back as similarity. Skipped when Docker is not available.
 */
@Testcontainers(disabledWithoutDocker = true)
class PgVectorChunkStoreTest extends ChunkStoreContract {
    private static final String TABLE = "rag_basics_test";

    @Container
    static PostgreSQLContainer pg = new PostgreSQLContainer(DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private static JdbcTemplate jdbc() {
        return new JdbcTemplate(new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()));
    }

    /** A fresh table per test, built the way the auto-configuration builds it from application.yml. */
    @Override
    protected ChunkStore store() {
        JdbcTemplate jdbc = jdbc();
        PgVectorStore vectors = PgVectorStore.builder(jdbc, embeddings).vectorTableName(TABLE).dimensions(FakeEmbeddingModel.DIMENSIONS)
                .distanceType(PgVectorStore.PgDistanceType.COSINE_DISTANCE).indexType(PgVectorStore.PgIndexType.HNSW)
                .initializeSchema(true).removeExistingVectorStoreTable(true).build();
        try {
            vectors.afterPropertiesSet();
        } catch (Exception e) {
            throw new IllegalStateException("could not create the vector table", e);
        }
        return new PgVectorChunkStore(vectors, jdbc, TABLE);
    }

    @Test
    void itSaysWhatItIsAndRefusesATableNameThatIsNotAPlainIdentifier() {
        assertThat(store().name()).isEqualTo("pgvector");
        for (String bad : new String[]{null, "", "Store", "a b", "t; drop table x", "public.t"}) {
            assertThatThrownBy(() -> new PgVectorChunkStore(null, null, bad)).as(String.valueOf(bad)).isInstanceOf(IllegalStateException.class).hasMessageContaining("table-name");
        }
    }
}
