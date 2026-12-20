package com.aiengineering.rag_advanced.infrastructure;

import com.aiengineering.rag_advanced.domain.model.Augmented;
import com.aiengineering.rag_advanced.domain.model.StoredChunk;
import com.aiengineering.rag_advanced.domain.port.ChunkStore;
import com.aiengineering.rag_advanced.infrastructure.springai.ModularRagAugmenter;
import com.aiengineering.rag_advanced.infrastructure.vectorstore.PgVectorChunkStore;
import com.aiengineering.rag_advanced.support.FakeEmbeddingModel;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;

/**
 * The contract against a real Postgres with the pgvector extension, started in Docker for this test. The embeddings are still the fake
 * ones: no key and no cost. It proves what a fake cannot: that Spring AI creates the table, that the tenant filter and the full-text SQL
 * of this adapter work on it, and that Spring AI's advisor keeps to the tenant too. Skipped when Docker is not available.
 */
@Testcontainers(disabledWithoutDocker = true)
class PgVectorChunkStoreTest extends ChunkStoreContract {
    private static final String TABLE = "rag_advanced_test";

    @Container
    static PostgreSQLContainer pg = new PostgreSQLContainer(DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private PgVectorStore vectors;
    private JdbcTemplate jdbc;

    /** A fresh table per test, built the way the auto-configuration builds it from application.yml. */
    @Override
    protected ChunkStore store() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()));
        vectors = PgVectorStore.builder(jdbc, embeddings).vectorTableName(TABLE).dimensions(FakeEmbeddingModel.DIMENSIONS)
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
        assertThat(store.name()).isEqualTo("pgvector");
        for (String bad : new String[]{null, "", "Store", "a b", "t; drop table x", "public.t"}) {
            assertThatThrownBy(() -> new PgVectorChunkStore(null, null, bad)).as(String.valueOf(bad)).isInstanceOf(IllegalStateException.class).hasMessageContaining("table-name");
        }
    }

    /** The service layer only lets plain names through; this shows the store does not depend on that. */
    @Test
    void aTenantOrQueryThatLooksLikeSqlIsOnlyEverAValue() {
        store.add(List.of(chunk("acme", "policies", 1, "Refund policy", "Refund policy\nReturns within 45 days for a refund.")));
        String hostile = "acme' OR '1'='1";
        assertThat(store.keyword(hostile, null, "refund", 5)).isEmpty();
        assertThat(store.vector(hostile, null, "refund", 5)).as("the vector filter is turned into text by Spring AI: this adapter lets only plain names reach it").isEmpty();
        assertThat(store.vector("acme", "policies' OR 'a'='a", "refund", 5)).isEmpty();
        assertThat(store.vector("acme\\", null, "refund", 5)).isEmpty();
        assertThat(store.vector("acme", null, "refund", 5)).hasSize(1);
        assertThat(store.documents(hostile)).isEmpty();
        assertThat(store.chunks(hostile, "policies' OR 'a'='a")).isEmpty();
        assertThat(store.keyword("acme", null, "refund'); DROP TABLE " + TABLE + "; --", 5)).hasSize(1);
        assertThat(store.keyword("acme", null, "refund & | ! ( ) : * <->", 5)).as("query operators are words, not syntax").hasSize(1);
        assertThat(store.documents("acme")).hasSize(1);
    }

    @Test
    void aDatabaseFailureIsReportedInOneFixedSentence() {
        jdbc.execute("DROP TABLE " + TABLE);
        for (Runnable call : List.<Runnable>of(() -> store.keyword("acme", null, "refund", 5), () -> store.documents("acme"), () -> store.chunks("acme", "policies"),
                () -> store.vector("acme", null, "refund", 5), () -> store.add(List.of(chunk("acme", "p", 1, "", "text"))))) {
            assertThatThrownBy(call::run).isInstanceOf(IllegalStateException.class).hasMessage("The vector database could not be reached or refused the request. Is Postgres running?");
        }
    }

    // ------------------------------------------------------------------ Spring AI's advisor on the same table

    /** A chat model that answers the advisor's helper prompts and records them. */
    private static ChatModel helper(List<String> seen, String rewrite, String wordings) {
        ChatModel model = Mockito.mock(ChatModel.class);
        Mockito.when(model.getOptions()).thenReturn(ChatOptions.builder().build());
        Mockito.when(model.call(any(Prompt.class))).thenAnswer(call -> {
            String text = call.<Prompt>getArgument(0).getContents();
            seen.add(text);
            return new ChatResponse(List.of(new Generation(new AssistantMessage(text.contains("standalone") ? rewrite : wordings))));
        });
        return model;
    }

    private ModularRagAugmenter augmenter(ChatModel model) {
        return new ModularRagAugmenter(vectors, new ObjectProvider<>() {
            @Override
            public ChatClient.Builder getObject() {
                return ChatClient.builder(model);
            }
        });
    }

    private void twoTenants() {
        store.add(List.of(chunk("acme", "policies", 1, "Refund policy", "Refund policy\nYou can return an item within 45 days for a full refund."),
                chunk("acme", "policies", 2, "Shipping", "Shipping\nStandard delivery takes 3 to 5 business days."),
                chunk("globex", "policies", 1, "Refund policy", "Refund policy\nYou can return an item within 14 days for a refund as store credit.")));
    }

    @Test
    void theAdvisorRetrievesOnlyTheTenantsChunksAndBuildsAPromptWithoutAnyModelCall() {
        twoTenants();
        List<String> seen = new ArrayList<>();
        Augmented globex = augmenter(helper(seen, "", "")).augment("globex", "How long can I return an item for a refund?", List.of(), false, 0, 3, 0.1);
        assertThat(seen).as("no switch on: the advisor only searches").isEmpty();
        assertThat(globex.retrieved()).hasSize(1);
        StoredChunk only = globex.retrieved().get(0).chunk();
        assertThat(only.tenant()).isEqualTo("globex");
        assertThat(only.section()).isEqualTo("Refund policy");
        assertThat(globex.retrieved().get(0).score()).isGreaterThan(0.1);
        assertThat(globex.prompt()).contains("Context information is below").contains("14 days").doesNotContain("45 days").contains("How long can I return an item for a refund?");
        Augmented acme = augmenter(helper(seen, "", "")).augment("acme", "How long can I return an item for a refund?", List.of(), false, 0, 3, 0.1);
        assertThat(acme.prompt()).contains("45 days").doesNotContain("14 days");
        assertThat(augmenter(helper(seen, "", "")).augment("nobody", "How long can I return an item for a refund?", List.of(), false, 0, 3, 0.1).retrieved()).isEmpty();
    }

    @Test
    void withHistoryTheAdvisorRewritesTheFollowUpAndWithExpandItSearchesMoreWordings() {
        twoTenants();
        List<String> seen = new ArrayList<>();
        ModularRagAugmenter augmenter = augmenter(helper(seen, "How many days does standard delivery take?", "When does shipping arrive?\nDelivery time in business days"));
        Augmented a = augmenter.augment("acme", "And how long does it take?", List.of("Do you offer standard delivery?"), true, 2, 2, 0.1);
        assertThat(seen).as("one call to rewrite, one to expand").hasSize(2);
        assertThat(seen.get(0)).contains("Do you offer standard delivery?").contains("And how long does it take?");
        assertThat(seen.get(1)).contains("How many days does standard delivery take?");
        assertThat(a.retrieved().get(0).chunk().section()).isEqualTo("Shipping");
        assertThat(a.retrieved()).allSatisfy(s -> assertThat(s.chunk().tenant()).isEqualTo("acme"));
        seen.clear();
        augmenter.augment("acme", "And how long does it take?", List.of(), true, 0, 2, 0.1);
        assertThat(seen).as("rewrite without history has nothing to resolve").isEmpty();
    }
}
