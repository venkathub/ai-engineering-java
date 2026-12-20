package com.aiengineering.rag_advanced.infrastructure;

import com.aiengineering.rag_advanced.domain.model.DocumentInfo;
import com.aiengineering.rag_advanced.domain.model.Scored;
import com.aiengineering.rag_advanced.domain.model.StoredChunk;
import com.aiengineering.rag_advanced.domain.port.ChunkStore;
import com.aiengineering.rag_advanced.support.FakeEmbeddingModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What every {@link ChunkStore} must do, whatever it is built on. It runs against the test fake and against the real Postgres adapter,
 * so the services tested on the fake are tested on something that behaves like the database.
 */
abstract class ChunkStoreContract {
    protected final FakeEmbeddingModel embeddings = new FakeEmbeddingModel();
    protected ChunkStore store;

    protected abstract ChunkStore store();

    static StoredChunk chunk(String tenant, String source, int index, String section, String text) {
        return new StoredChunk(UUID.randomUUID().toString(), tenant, source, index, section, text, text);
    }

    private final StoredChunk refund = chunk("acme", "policies", 1, "Refund policy", "Refund policy\nYou can return an item within 45 days for a full refund.");
    private final StoredChunk shipping = chunk("acme", "policies", 2, "Shipping", "Shipping\nStandard delivery takes 3 to 5 business days.");
    private final StoredChunk peg = chunk("acme", "parts", 1, "Spare part NW-3717", "Spare part NW-3717\nTent peg, 18 cm, steel. 1 euro.");
    private final StoredChunk pole = chunk("acme", "parts", 2, "Spare part NW-7713", "Spare part NW-7713\nPole section, 38 cm, aluminium. 9 euros.");
    private final StoredChunk other = chunk("globex", "policies", 1, "Refund policy", "Refund policy\nYou can return an item within 14 days for a refund as store credit.");

    @BeforeEach
    void fill() {
        store = store();
    }

    private void shop() {
        store.add(List.of(refund, shipping));
        store.add(List.of(peg, pole));
        store.add(List.of(other));
    }

    @Test
    void anEmptyStoreHasNoDocumentsAndFindsNothing() {
        assertThat(store.documents("acme")).isEmpty();
        assertThat(store.chunks("acme", "policies")).isEmpty();
        assertThat(store.vector("acme", null, "refund", 5)).isEmpty();
        assertThat(store.keyword("acme", null, "refund", 5)).isEmpty();
        store.remove(List.of());
    }

    @Test
    void addedChunksAreEmbeddedAsTextOnlyAndListedPerTenant() {
        shop();
        assertThat(embeddings.calls.get(0)).as("the chunk text and nothing else is embedded").containsExactly(refund.text(), shipping.text());
        assertThat(store.documents("acme")).containsExactly(new DocumentInfo("acme", "parts", 2, peg.text().length() + pole.text().length()),
                new DocumentInfo("acme", "policies", 2, refund.text().length() + shipping.text().length()));
        assertThat(store.documents("globex")).containsExactly(new DocumentInfo("globex", "policies", 1, other.text().length()));
        assertThat(store.documents("nobody")).isEmpty();
        assertThat(store.chunks("acme", "policies")).containsExactly(refund, shipping);
        assertThat(store.chunks("globex", "policies")).as("the same source name, another owner").containsExactly(other);
        assertThat(store.chunks("globex", "parts")).isEmpty();
    }

    @Test
    void theContextThatDiffersFromTheSearchedTextComesBackFromEveryRead() {
        StoredChunk child = new StoredChunk(UUID.randomUUID().toString(), "acme", "tent", 1, "Trailhead", "Trailhead\nThe warranty is 5 years.",
                "Trailhead\nA two-person tent. The warranty is 5 years. Sand damage is not covered.");
        store.add(List.of(child));
        assertThat(embeddings.calls.get(0)).as("the small piece is what is embedded").containsExactly(child.text());
        assertThat(store.chunks("acme", "tent")).containsExactly(child);
        assertThat(store.vector("acme", null, "warranty years", 3)).extracting(Scored::chunk).containsExactly(child);
        assertThat(store.keyword("acme", null, "warranty", 3)).extracting(Scored::chunk).containsExactly(child);
    }

    @Test
    void vectorSearchReturnsTheClosestFirstAndOnlyTheTenantsOwnChunks() {
        shop();
        int before = embeddings.calls.size();
        List<Scored> hits = store.vector("acme", null, "return an item for a refund", 3);
        assertThat(embeddings.calls).as("one embedding call for the question").hasSize(before + 1);
        assertThat(hits).hasSize(3);
        assertThat(hits.get(0).chunk()).isEqualTo(refund);
        assertThat(hits).allSatisfy(h -> assertThat(h.chunk().tenant()).isEqualTo("acme"));
        assertThat(hits.get(0).score()).isGreaterThan(hits.get(1).score()).isLessThanOrEqualTo(1.0);
        assertThat(hits.get(1).score()).isGreaterThanOrEqualTo(hits.get(2).score()).isGreaterThan(0);
        assertThat(store.vector("globex", null, "return an item for a refund", 3)).extracting(Scored::chunk).containsExactly(other);
        assertThat(store.vector("nobody", null, "return an item for a refund", 3)).isEmpty();
        assertThat(store.vector("acme", "parts", "return an item for a refund", 5)).extracting(s -> s.chunk().source()).containsOnly("parts");
        assertThat(store.vector("acme", null, "refund", 1)).hasSize(1);
    }

    @Test
    void aChunkThatSharesNothingWithTheQuestionIsNotAVectorHit() {
        embeddings.sharedPart = false;
        shop();
        assertThat(store.vector("acme", null, "zebra", 5)).as("similarity 0 is not a hit").isEmpty();
    }

    @Test
    void keywordSearchNeedsOneSharedWordNotAllOfThemAndCallsNoModel() {
        shop();
        int before = embeddings.calls.size();
        List<Scored> hits = store.keyword("acme", null, "Can I please get a refund quickly?", 5);
        assertThat(hits).extracting(Scored::chunk).as("only one chunk of this tenant has the word").containsExactly(refund);
        assertThat(hits.get(0).score()).isGreaterThan(0);
        assertThat(store.keyword("acme", null, "refunds", 5)).extracting(Scored::chunk).as("word endings do not matter").containsExactly(refund);
        assertThat(store.keyword("globex", null, "refund", 5)).extracting(Scored::chunk).containsExactly(other);
        assertThat(store.keyword("nobody", null, "refund", 5)).isEmpty();
        assertThat(store.keyword("acme", null, "zebra", 5)).isEmpty();
        assertThat(store.keyword("acme", "parts", "refund", 5)).isEmpty();
        assertThat(store.keyword("acme", "parts", "tent peg steel", 5)).as("the source filter narrows, it does not empty").extracting(Scored::chunk).containsExactly(peg);
        assertThat(store.keyword("acme", null, "the of and", 5)).as("a question of small words only has nothing to look for").isEmpty();
        assertThat(embeddings.calls).as("no embedding call at all").hasSize(before);
    }

    /** Word endings are cut once, on both sides the same way. Cutting the question's words twice turns "purchase" into a word no text contains. */
    @Test
    void keywordSearchFindsWordsWhoseStemCouldBeCutAgain() {
        StoredChunk terms = chunk("acme", "terms", 1, "Terms", "Terms\nA purchase needs a license. The warehouse sends a response about your courses.");
        store.add(List.of(terms));
        for (String word : List.of("purchase", "license", "warehouse", "response", "courses", "purchases", "Is my purchase covered?")) {
            assertThat(store.keyword("acme", null, word, 5)).as(word).extracting(Scored::chunk).containsExactly(terms);
        }
        assertThat(store.keyword("acme", null, "parent-child", 5)).isEmpty();
    }

    @Test
    void keywordSearchFindsAnExactCodeAndKeepsToTheLimit() {
        shop();
        assertThat(store.keyword("acme", null, "How much is NW-3717?", 5).get(0).chunk()).isEqualTo(peg);
        assertThat(store.keyword("acme", null, "What is spare part NW-7713?", 5).get(0).chunk()).isEqualTo(pole);
        assertThat(store.keyword("acme", null, "spare part", 1)).hasSize(1);
    }

    /** Chunk ids are random, so ordering ties by id would reshuffle the list every time a document is added again. */
    @Test
    void keywordHitsWithTheSameScoreComeBackInDocumentOrderHoweverOftenTheyAreAddedAgain() {
        for (int round = 0; round < 3; round++) {
            List<StoredChunk> parts = new java.util.ArrayList<>();
            for (int i = 6; i >= 1; i--) parts.add(chunk("acme", "catalogue", i, "Item " + i, "Spare part for the tent, item " + i + "."));
            parts.add(chunk("acme", "appendix", 1, "Item 0", "Spare part for the tent, item 0."));
            List<String> old = store.chunks("acme", "catalogue").stream().map(StoredChunk::id).toList();
            store.add(parts);
            store.remove(old);
            store.remove(store.chunks("acme", "appendix").stream().limit(round == 0 ? 0 : 1).map(StoredChunk::id).toList());
            List<Scored> hits = store.keyword("acme", null, "spare part", 10);
            assertThat(hits).as("round " + round).extracting(h -> h.chunk().source() + "#" + h.chunk().index())
                    .containsExactly("appendix#1", "catalogue#1", "catalogue#2", "catalogue#3", "catalogue#4", "catalogue#5", "catalogue#6");
            assertThat(hits.stream().map(Scored::score).distinct()).as("they really are ties").hasSize(1);
        }
    }

    @Test
    void removedChunksAreGoneFromEveryRead() {
        shop();
        store.remove(List.of(refund.id(), peg.id()));
        assertThat(store.chunks("acme", "policies")).containsExactly(shipping);
        assertThat(store.documents("acme")).extracting(DocumentInfo::chunks).containsExactly(1, 1);
        assertThat(store.keyword("acme", null, "refund", 5)).isEmpty();
        assertThat(store.vector("acme", null, "refund", 5)).extracting(Scored::chunk).doesNotContain(refund, peg);
        assertThat(store.chunks("globex", "policies")).as("another tenant's chunk of the same name is untouched").containsExactly(other);
    }

    @Test
    void whenEmbeddingFailsNothingIsStored() {
        embeddings.failure = new IllegalStateException("rate limited");
        assertThatThrownBy(() -> store.add(List.of(refund, shipping))).hasMessageContaining("rate limited");
        embeddings.failure = null;
        assertThat(store.documents("acme")).isEmpty();
    }
}
