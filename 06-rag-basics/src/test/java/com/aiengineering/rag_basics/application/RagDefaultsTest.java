package com.aiengineering.rag_basics.application;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A wrong setting stops the app at start-up with a message that names the property. */
class RagDefaultsTest {
    @Test
    void theValuesShippedInApplicationYmlAreAcceptedAndAreTheOnesTheReadmeQuotes() throws Exception {
        var env = new StandardEnvironment();
        for (var ps : new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))) env.getPropertySources().addLast(ps);
        var d = new RagDefaults(env.getRequiredProperty("app.rag.chunk-size", Integer.class), env.getRequiredProperty("app.rag.overlap", Integer.class),
                env.getRequiredProperty("app.rag.top-k", Integer.class), env.getRequiredProperty("app.rag.threshold", Double.class),
                env.getRequiredProperty("app.rag.max-documents", Integer.class), env.getRequiredProperty("app.rag.max-chunks-per-document", Integer.class),
                env.getRequiredProperty("app.rag.max-answer-tokens", Integer.class));
        assertThat(List.of(d.chunkSize(), d.overlap(), d.topK(), d.maxDocuments(), d.maxChunksPerDocument(), d.maxAnswerTokens())).containsExactly(500, 50, 4, 50, 100, 500);
        assertThat(d.threshold()).isEqualTo(0.22);
        assertThat(env.getProperty("spring.ai.openai.embedding.metadata-mode")).as("only the chunk text is embedded, not its metadata").isEqualTo("none");
    }

    @Test
    void eachWrongValueNamesItsOwnProperty() {
        assertThatThrownBy(() -> new RagDefaults(50, 0, 4, 0.25, 50, 100, 500)).hasMessageContaining("app.rag.chunk-size");
        assertThatThrownBy(() -> new RagDefaults(500, 300, 4, 0.25, 50, 100, 500)).hasMessageContaining("app.rag.overlap");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 0, 0.25, 50, 100, 500)).hasMessageContaining("app.rag.top-k");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 4, 1.5, 50, 100, 500)).hasMessageContaining("app.rag.threshold");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 4, 0.25, 0, 100, 500)).hasMessageContaining("app.rag.max-documents");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 4, 0.25, 50, 0, 500)).hasMessageContaining("app.rag.max-chunks-per-document");
        assertThatThrownBy(() -> new RagDefaults(500, 50, 4, 0.25, 50, 100, 10)).hasMessageContaining("app.rag.max-answer-tokens");
    }
}
