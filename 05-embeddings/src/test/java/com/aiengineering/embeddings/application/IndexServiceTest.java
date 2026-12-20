package com.aiengineering.embeddings.application;

import com.aiengineering.embeddings.domain.model.Hit;
import com.aiengineering.embeddings.support.FakeEmbedder;
import com.aiengineering.embeddings.support.Wiring;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Indexing and querying through the real service, store and cache, with a fake embedder. */
class IndexServiceTest {
    static final String REFUND = "Our refund policy allows returns", PASSWORD = "Reset your password on the login page", SHIPPING = "Shipping and delivery of a parcel";

    FakeEmbedder model;
    Wiring w;
    IndexService index;

    @BeforeEach
    void setUp() {
        model = new FakeEmbedder();
        w = new Wiring(model);
        index = w.indexes;
    }

    @Test
    void indexingEmbedsAllTextsInOneRequestAndTheIndexRemembersItsModel() {
        var a = index.add("faq", List.of(REFUND, PASSWORD, SHIPPING), null, null);
        assertThat(a.added()).isEqualTo(3);
        assertThat(a.items()).isEqualTo(3);
        assertThat(a.model()).isEqualTo("fake-small");
        assertThat(a.dimensions()).isEqualTo(16);
        assertThat(model.calls).containsExactly(3);
        var c = index.content("faq");
        assertThat(c.texts()).containsExactly(REFUND, PASSWORD, SHIPPING);
        assertThat(c.info().bytes()).as("3 vectors x 16 numbers x 4 bytes").isEqualTo(192);
    }

    @Test
    void searchingEmbedsOnlyTheQueryAndComparesItWithEveryStoredVector() {
        index.add("faq", List.of(REFUND, PASSWORD, SHIPPING), null, null);
        var r = index.search("faq", "money back please", 2, null);
        assertThat(r.hits().get(0).text()).isEqualTo(REFUND);
        assertThat(r.hits().get(0).id()).isEqualTo(1);
        assertThat(r.hits()).hasSize(2);
        assertThat(r.scanned()).isEqualTo(3);
        assertThat(model.calls).as("indexing sent 3 texts once; the search sent 1").containsExactly(3, 1);
        assertThat(r.inputTokens()).isEqualTo(3);
    }

    @Test
    void aMinimumScoreTurnsAnUnrelatedQuestionIntoNoHits() {
        index.add("faq", List.of(REFUND, PASSWORD), null, null);
        assertThat(index.search("faq", "cat dog pet", 3, null).hits()).as("top-K alone returns K texts, relevant or not").hasSize(2);
        assertThat(index.search("faq", "cat dog pet", 3, 0.5).hits()).isEmpty();
    }

    @Test
    void theSameQuestionTwiceIsEmbeddedOnce() {
        index.add("faq", List.of(REFUND), null, null);
        index.search("faq", "money back", null, null);
        var again = index.search("faq", "money back", null, null);
        assertThat(again.cacheHits()).isEqualTo(1);
        assertThat(again.inputTokens()).isZero();
        assertThat(again.topK()).isEqualTo(3);
        assertThat(model.calls).hasSize(2);
    }

    @Test
    void textsAlreadyInTheIndexAreSkippedAndCostNothing() {
        index.add("faq", List.of(REFUND, PASSWORD), null, null);
        var a = index.add("faq", List.of(PASSWORD, SHIPPING, SHIPPING), null, null);
        assertThat(a.added()).isEqualTo(1);
        assertThat(a.skippedDuplicates()).isEqualTo(1);
        assertThat(a.items()).isEqualTo(3);
        assertThat(model.calls).containsExactly(2, 1);
        var nothingNew = index.add("faq", List.of(REFUND), null, null);
        assertThat(nothingNew.added()).isZero();
        assertThat(nothingNew.items()).isEqualTo(3);
        assertThat(nothingNew.inputTokens()).isZero();
        assertThat(model.calls).hasSize(2);
    }

    @Test
    void anIndexRefusesVectorsOfAnotherModelOrSize() {
        index.add("faq", List.of(REFUND), null, null);
        assertThatThrownBy(() -> index.add("faq", List.of(PASSWORD), "fake-large", null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot be compared").hasMessageContaining("fake-small");
        assertThatThrownBy(() -> index.add("faq", List.of(PASSWORD), null, 8)).isInstanceOf(IllegalArgumentException.class);
        assertThat(index.content("faq").texts()).containsExactly(REFUND);
        assertThat(model.calls).as("refused before embedding").hasSize(1);
    }

    @Test
    void anIndexBuiltWithAShortSizeSearchesWithThatSize() {
        index.add("short", List.of(REFUND, PASSWORD), null, 8);
        assertThat(index.content("short").info().dimensions()).isEqualTo(8);
        var r = index.search("short", "money back", 1, null);
        assertThat(r.hits()).extracting(Hit::text).containsExactly(REFUND);
        assertThat(model.options.get(1).dimensions()).as("the query was embedded at the index's size").isEqualTo(8);
        index.add("short", List.of(SHIPPING), null, null);
        assertThat(model.options.get(2).dimensions()).as("adding without naming a size uses the index's size").isEqualTo(8);
    }

    @Test
    void anIndexOfTheOtherModelSearchesWithThatModel() {
        index.add("large", List.of(REFUND), "fake-large", null);
        index.search("large", "money back", 1, null);
        index.add("large", List.of(PASSWORD), null, null);
        assertThat(model.options).extracting(o -> o.model()).containsExactly("fake-large", "fake-large", "fake-large");
        assertThat(model.options.get(1).dimensions()).isNull();
    }

    @Test
    void anUnknownIndexIsEmptyAndSearchingItCostsNothing() {
        var r = index.search("nothing-here", "money back", null, null);
        assertThat(r.hits()).isEmpty();
        assertThat(r.scanned()).isZero();
        assertThat(model.calls).isEmpty();
        assertThat(index.content("nothing-here").info().items()).isZero();
        assertThat(index.delete("nothing-here").removedItems()).isZero();
    }

    @Test
    void indexesAreSeparateAndCanBeListedAndDeleted() {
        index.add("faq", List.of(REFUND, PASSWORD), null, null);
        index.add("pets", List.of("cat", "dog", "pet"), null, null);
        assertThat(index.list()).extracting(i -> i.name() + ":" + i.items()).containsExactly("faq:2", "pets:3");
        assertThat(index.search("pets", "money back", 3, 0.5).hits()).isEmpty();
        assertThat(index.delete("faq").removedItems()).isEqualTo(2);
        assertThat(index.list()).hasSize(1);
        assertThat(index.delete("faq").removedItems()).as("deleting again is not an error").isZero();
    }

    @Test
    void theNumberOfIndexesAndTheirSizeAreLimited() {
        for (String name : List.of("a", "b", "c")) index.add(name, List.of(REFUND), null, null);
        assertThatThrownBy(() -> index.add("d", List.of(REFUND), null, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("At most 3");
        index.add("a", IntStream.range(0, 9).mapToObj(i -> "text " + i).toList(), null, null);
        assertThatThrownBy(() -> index.add("a", List.of("one too many"), null, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at most 10");
        assertThat(index.content("a").texts()).hasSize(10);
    }

    @Test
    void badNamesAndInputsAreRefusedBeforeAnythingHappens() {
        assertThatThrownBy(() -> index.add("bad name", List.of(REFUND), null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.add("faq", List.of(), null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.search("faq", " ", null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.search("faq", "q", 0, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.search("faq", "q", null, 1.5)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.content("../etc")).isInstanceOf(IllegalArgumentException.class);
        assertThat(model.calls).isEmpty();
    }

    @Test
    void whenEmbeddingFailsNothingIsStored() {
        model.failure = new IllegalStateException("rate limited");
        assertThatThrownBy(() -> index.add("faq", List.of(REFUND), null, null)).hasMessage("rate limited");
        assertThat(index.list()).isEmpty();
    }

    @Test
    void namingASmallerModelForAnIndexOfTheLargerOneGetsTheSameExplanation() {
        index.add("big", List.of(REFUND), "fake-large", null);
        // The index's size (32) is not even valid for fake-small (16): the answer must still be about the model, not about a size nobody sent.
        assertThatThrownBy(() -> index.add("big", List.of(PASSWORD), "fake-small", null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot be compared").hasMessageContaining("fake-large");
        assertThat(index.content("big").texts()).containsExactly(REFUND);
        assertThat(model.calls).hasSize(1);
    }

    @Test
    void aRefusedAddLeavesNoEmptyIndexBehind() {
        assertThatThrownBy(() -> w.store.add("ghost", "fake-small", 16, List.of("a", "b"), List.of(new float[16], new float[4])))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("4 dimensions");
        assertThat(w.store.list()).as("not created, and the first, valid vector was not stored either").isEmpty();
        w.store.add("faq", "fake-small", 16, List.of("a"), List.of(new float[16]));
        assertThatThrownBy(() -> w.store.add("faq", "fake-large", 32, List.of("b"), List.of(new float[32]))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot be compared");
        assertThat(w.store.entries("faq")).hasSize(1);
    }

    @Test
    void indexNamesWithADotAreRefused() {
        for (String name : List.of("notes.js", "page.html", "v1.2")) {
            assertThatThrownBy(() -> index.add(name, List.of(REFUND), null, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Index name");
            assertThatThrownBy(() -> index.content(name)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> index.delete(name)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(model.calls).isEmpty();
    }
}
