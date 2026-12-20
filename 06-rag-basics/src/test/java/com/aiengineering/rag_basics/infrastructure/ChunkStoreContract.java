package com.aiengineering.rag_basics.infrastructure;

import com.aiengineering.rag_basics.domain.model.DocumentInfo;
import com.aiengineering.rag_basics.domain.model.Scored;
import com.aiengineering.rag_basics.domain.model.StoredChunk;
import com.aiengineering.rag_basics.domain.port.ChunkStore;
import com.aiengineering.rag_basics.support.FakeEmbeddingModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What every {@link ChunkStore} must do, whatever keeps the vectors. Each adapter's test extends this and supplies an empty store. */
abstract class ChunkStoreContract {
    protected final FakeEmbeddingModel embeddings = new FakeEmbeddingModel();

    /** An empty store that embeds with {@link #embeddings}. */
    protected abstract ChunkStore store();

    private static StoredChunk chunk(String source, int index, String text) {
        return new StoredChunk(UUID.randomUUID().toString(), source, index, text);
    }

    private static final StoredChunk REFUND = chunk("refunds", 1, "Refund policy: return an item within 45 days for a full refund.");
    private static final StoredChunk LABEL = chunk("refunds", 2, "A prepaid return label is sent by email.");
    private static final StoredChunk SHIPPING = chunk("shipping", 1, "Shipping takes 3 to 5 business days with a tracking code.");

    @Test
    void anEmptyStoreHasNoDocumentsAndFindsNothing() {
        ChunkStore s = store();
        assertThat(s.documents()).isEmpty();
        assertThat(s.chunks("refunds")).isEmpty();
        assertThat(s.nearest("refund", 3)).isEmpty();
        s.remove(List.of());
        s.remove(List.of(UUID.randomUUID().toString()));
    }

    @Test
    void addedChunksAreEmbeddedListedByDocumentAndReturnedInOrder() {
        ChunkStore s = store();
        s.add(List.of(LABEL, REFUND, SHIPPING));
        assertThat(embeddings.textsEmbedded()).as("one vector per chunk").isEqualTo(3);
        assertThat(s.documents()).containsExactly(new DocumentInfo("refunds", 2, REFUND.text().length() + LABEL.text().length()),
                new DocumentInfo("shipping", 1, SHIPPING.text().length()));
        assertThat(s.chunks("refunds")).as("by index, whatever order they were added in").containsExactly(REFUND, LABEL);
        assertThat(s.chunks("nothing")).isEmpty();
    }

    @Test
    void nearestEmbedsTheQuestionAndReturnsTheClosestFirstWithAScore() {
        ChunkStore s = store();
        s.add(List.of(REFUND, LABEL, SHIPPING));
        int before = embeddings.calls.size();
        List<Scored> found = s.nearest("return an item for a refund", 2);
        assertThat(embeddings.calls.size() - before).isEqualTo(1);
        assertThat(found).as("k limits the result").hasSize(2);
        assertThat(found.get(0).chunk()).isEqualTo(REFUND);
        assertThat(found.get(0).score()).isBetween(0.5, 1.0);
        assertThat(found.get(1).score()).isLessThan(found.get(0).score());
        List<Scored> all = s.nearest("tracking code", 10);
        assertThat(all).as("no threshold here: every chunk comes back, even unrelated ones").hasSize(3);
        assertThat(all.get(0).chunk()).isEqualTo(SHIPPING);
        assertThat(all.get(2).score()).as("unrelated, but not exactly 0").isBetween(0.001, 0.1);
    }

    @Test
    void removedChunksAreGoneFromTheListAndFromTheSearch() {
        ChunkStore s = store();
        s.add(List.of(REFUND, LABEL, SHIPPING));
        s.remove(List.of(REFUND.id(), LABEL.id()));
        assertThat(s.documents()).extracting(DocumentInfo::source).containsExactly("shipping");
        assertThat(s.chunks("refunds")).isEmpty();
        assertThat(s.nearest("return an item for a refund", 5)).extracting(Scored::chunk).containsExactly(SHIPPING);
    }

    @Test
    void whenEmbeddingFailsNothingIsStored() {
        ChunkStore s = store();
        embeddings.failure = new IllegalStateException("rate limited");
        assertThatThrownBy(() -> s.add(List.of(REFUND))).hasMessageContaining("rate limited");
        embeddings.failure = null;
        assertThat(s.documents()).isEmpty();
        assertThat(s.chunks("refunds")).isEmpty();
    }

    @Test
    void whenEmbeddingFailsInTheMiddleOfADocumentNoneOfItsChunksStay() {
        ChunkStore s = store();
        embeddings.failOnText = 2;   // the first chunk is embedded, the second fails
        assertThatThrownBy(() -> s.add(List.of(REFUND, LABEL, SHIPPING))).hasMessageContaining("rate limited");
        embeddings.failOnText = 0;
        assertThat(s.documents()).isEmpty();
        assertThat(s.chunks("refunds")).isEmpty();
        assertThat(s.nearest("return an item for a refund", 5)).as("no half-stored chunk can be retrieved").isEmpty();
    }

    @Test
    void aChunkThatSharesNothingWithTheQuestionIsNotReturnedAtAll() {
        ChunkStore s = store();
        embeddings.sharedPart = false;   // now "no common word" means a score of exactly 0
        s.add(List.of(REFUND, SHIPPING));
        assertThat(s.nearest("bitcoin exchange rate", 5)).as("a score of 0 is no match: both stores leave it out").isEmpty();
        assertThat(s.nearest("tracking code", 5)).extracting(Scored::chunk).containsExactly(SHIPPING);
    }
}
