package com.aiengineering.embeddings.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A wrong setting stops the app at start-up with a message that names the property. */
class EmbeddingDefaultsTest {
    private static EmbeddingDefaults with(String model, String models, int cache, int indexes, int items) {
        return new EmbeddingDefaults(model, models, cache, indexes, items);
    }

    @Test
    void theShippedShapeIsReadAndSizesAreKnown() {
        var d = with("small", "small:1536, large:3072", 0, 1, 1);
        assertThat(d.models()).containsEntry("small", 1536).containsEntry("large", 3072);
        assertThat(d.size(d.options(null, null))).isEqualTo(1536);
        assertThat(d.size(d.options("large", 256))).isEqualTo(256);
        assertThat(d.options("small", 1536).dimensions()).as("the full size is 'no size'").isNull();
        assertThat(d.cacheMaxEntries()).as("0 switches the cache off").isZero();
    }

    @Test
    void badModelListsAreRefusedWithTheirPropertyName() {
        for (String bad : new String[]{"small", "small:15x6", ":1536", "small:1536:9", "small:1536,,large:3072"}) {
            assertThatThrownBy(() -> with("small", bad, 10, 1, 1)).as(bad).isInstanceOf(IllegalStateException.class).hasMessageContaining("app.embeddings.models");
        }
        assertThatThrownBy(() -> with("small", "small:0", 10, 1, 1)).isInstanceOf(IllegalStateException.class).hasMessageContaining("at least 8");
        assertThatThrownBy(() -> with("small", "small:1536,small:256", 10, 1, 1)).isInstanceOf(IllegalStateException.class).hasMessageContaining("twice");
        assertThatThrownBy(() -> with("other", "small:1536", 10, 1, 1)).isInstanceOf(IllegalStateException.class).hasMessageContaining("app.embeddings.model");
    }

    @Test
    void eachLimitNamesItsOwnProperty() {
        assertThatThrownBy(() -> with("small", "small:1536", -1, 1, 1)).hasMessageContaining("cache-max-entries");
        assertThatThrownBy(() -> with("small", "small:1536", 10, 0, 1)).hasMessageContaining("max-indexes");
        assertThatThrownBy(() -> with("small", "small:1536", 10, 1, 0)).hasMessageContaining("max-items-per-index");
    }
}
