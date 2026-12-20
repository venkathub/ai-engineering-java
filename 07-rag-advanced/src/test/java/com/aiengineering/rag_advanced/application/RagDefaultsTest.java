package com.aiengineering.rag_advanced.application;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RagDefaultsTest {
    @Test
    void theValuesInApplicationYmlAreAccepted() throws Exception {
        var env = new StandardEnvironment();
        for (var ps : new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))) env.getPropertySources().addLast(ps);
        java.util.function.Function<String, Integer> i = k -> env.getRequiredProperty("app.rag." + k, Integer.class);
        RagDefaults d = new RagDefaults(i.apply("chunk-size"), i.apply("overlap"), i.apply("child-size"), i.apply("top-k"), i.apply("candidates"),
                env.getRequiredProperty("app.rag.threshold", Double.class), i.apply("expand"), i.apply("rerank-min"), i.apply("max-documents"), i.apply("max-chunks-per-document"));
        assertThat(d.chunkSize()).isEqualTo(500);
        assertThat(d.childSize()).isEqualTo(200);
        assertThat(d.topK()).isEqualTo(3);
        assertThat(d.candidates()).as("wider than top-k, so a later stage has something to choose from").isEqualTo(8);
        assertThat(d.threshold()).isEqualTo(0.22);
        assertThat(d.rerankMin()).isEqualTo(3);
        assertThat(env.getRequiredProperty("app.rag.max-answer-tokens", Integer.class)).isEqualTo(500);
        assertThat(env.getRequiredProperty("spring.ai.openai.embedding.metadata-mode")).as("only the chunk text is embedded").isEqualTo("none");
        assertThat(env.getRequiredProperty("spring.ai.vectorstore.pgvector.table-name")).isEqualTo("rag_advanced_chunks");
    }

    @Test
    void aWrongValueStopsTheAppWithAMessageThatNamesTheProperty() {
        assertThatThrownBy(() -> new RagDefaults(50, 50, 200, 3, 8, 0.22, 2, 3, 50, 100)).hasMessageContaining("app.rag.chunk-size");
        assertThatThrownBy(() -> new RagDefaults(500, 300, 200, 3, 8, 0.22, 2, 3, 50, 100)).hasMessageContaining("app.rag.overlap");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 600, 3, 8, 0.22, 2, 3, 50, 100)).hasMessageContaining("app.rag.child-size");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 200, 9, 9, 0.22, 2, 3, 50, 100)).hasMessageContaining("app.rag.top-k");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 200, 3, 2, 0.22, 2, 3, 50, 100)).as("fewer candidates than passages").hasMessageContaining("app.rag.candidates");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 200, 3, 8, 1.5, 2, 3, 50, 100)).hasMessageContaining("app.rag.threshold");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 200, 3, 8, Double.NaN, 2, 3, 50, 100)).hasMessageContaining("app.rag.threshold");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 200, 3, 8, 0.22, 0, 3, 50, 100)).hasMessageContaining("app.rag.expand");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 200, 3, 8, 0.22, 2, 11, 50, 100)).hasMessageContaining("app.rag.rerank-min");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 200, 3, 8, 0.22, 2, 3, 0, 100)).hasMessageContaining("app.rag.max-documents");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 200, 3, 8, 0.22, 2, 3, 50, 0)).hasMessageContaining("app.rag.max-chunks-per-document");
    }
}
