package com.aiengineering.rag_basics.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A wrong setting stops the app at start-up with a message that names the property. */
class RagDefaultsTest {
    @Test
    void theShippedValuesAreAccepted() {
        var d = new RagDefaults(500, 50, 4, 0.25, 50, 100, 500);
        assertThat(d.chunkSize()).isEqualTo(500);
        assertThat(d.maxChunksPerDocument()).isEqualTo(100);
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
