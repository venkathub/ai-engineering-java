package com.aiengineering.embeddings.application;

import com.aiengineering.embeddings.domain.model.Ranked;
import com.aiengineering.embeddings.support.FakeEmbedder;
import com.aiengineering.embeddings.support.Wiring;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** The use cases through the real service and cache, with a fake embedder. No Spring context, no network. */
class EmbeddingServiceTest {
    static final String REFUND = "Our refund policy allows returns", PASSWORD = "Reset your password on the login page", SHIPPING = "Shipping and delivery of a parcel";
    static final List<String> CORPUS = List.of(PASSWORD, REFUND, SHIPPING);

    FakeEmbedder model;
    Wiring w;
    EmbeddingService service;

    @BeforeEach
    void setUp() {
        model = new FakeEmbedder();
        w = new Wiring(model);
        service = w.embeddings;
    }

    private static List<String> order(List<Ranked> results) {
        return results.stream().map(Ranked::text).toList();
    }

    // ------------------------------------------------------------------ one vector

    @Test
    void aVectorIsDescribedBySizeLengthAndItsFirstNumbers() {
        var v = service.vector("  refund money  ", null, null, null);
        assertThat(v.text()).isEqualTo("refund money");
        assertThat(v.model()).isEqualTo("fake-small");
        assertThat(v.dimensions()).isEqualTo(16);
        assertThat(v.bytes()).as("4 bytes per number").isEqualTo(64);
        assertThat(v.norm()).isCloseTo(1.0, within(1e-6));
        assertThat(v.first()).as("a preview, not all of them").hasSize(8);
        assertThat(v.inputTokens()).isEqualTo(2);
        assertThat(v.cached()).isFalse();
    }

    @Test
    void theSecondLookAtTheSameTextIsFreeUnlessTheCacheIsSwitchedOff() {
        service.vector("refund", null, null, null);
        var again = service.vector("refund", null, null, null);
        assertThat(again.cached()).isTrue();
        assertThat(again.inputTokens()).isZero();
        assertThat(model.calls).as("one provider request for two looks").hasSize(1);
        var forced = service.vector("refund", null, null, false);
        assertThat(forced.cached()).isFalse();
        assertThat(model.calls).hasSize(2);
    }

    @Test
    void aShorterSizeAndAnotherModelAreSeparateVectors() {
        assertThat(service.vector("refund", null, 8, null).dimensions()).isEqualTo(8);
        assertThat(service.vector("refund", "fake-large", null, null).dimensions()).isEqualTo(32);
        assertThat(service.vector("refund", null, 16, null).dimensions()).as("the full size, spelled out").isEqualTo(16);
        assertThat(model.calls).as("three different vectors of the same text: none may come from another's cache entry").hasSize(3);
        assertThat(model.options.get(2).dimensions()).as("the full size is sent as 'no size'").isNull();
    }

    @Test
    void onlyListedModelsAndSizesAreAccepted() {
        assertThatThrownBy(() -> service.vector("x", "gpt-anything", null, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("fake-small");
        assertThatThrownBy(() -> service.vector("x", null, 17, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("8 to 16");
        assertThatThrownBy(() -> service.vector("x", null, 7, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.vector(" ", null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(model.calls).as("refused before any provider request").isEmpty();
    }

    // ------------------------------------------------------------------ two texts

    @Test
    void sameMeaningWithoutASharedWordIsCloseByVectorAndZeroByKeywords() {
        var c = service.compare("money back", "refund returns", null, null);
        assertThat(c.cosine()).isCloseTo(1.0, within(1e-6));
        assertThat(c.dot()).isCloseTo(c.cosine(), within(1e-6));
        assertThat(c.euclidean()).isCloseTo(0.0, within(1e-3));
        assertThat(c.keywordOverlap()).isZero();
        assertThat(model.calls).as("both texts in ONE request").containsExactly(2);
        assertThat(c.inputTokens()).isEqualTo(4);
    }

    @Test
    void unrelatedTextsAreFarApart() {
        var c = service.compare("refund", "password", null, null);
        assertThat(c.cosine()).isZero();
        assertThat(c.euclidean()).isCloseTo(Math.sqrt(2), within(1e-6));
    }

    // ------------------------------------------------------------------ ranking

    @Test
    void rankingPutsTheTextWithTheSameMeaningFirstInOneRequest() {
        var r = service.rank("money back please", CORPUS, null, null, null);
        assertThat(r.results().get(0).text()).isEqualTo(REFUND);
        assertThat(r.results().get(0).rank()).isEqualTo(1);
        assertThat(r.results().get(0).keywordOverlap()).as("found without one shared word").isZero();
        assertThat(r.measure()).isEqualTo("cosine");
        assertThat(model.calls).as("the query and three texts travel together").containsExactly(4);
        assertThat(r.providerCalls()).isEqualTo(1);
        assertThat(r.cacheHits()).isZero();
    }

    @Test
    void theKeywordRankShowsWhatSharedWordsWouldHaveChosen() {
        // "page" is shared with the login text; nothing is shared with the refund text, which is the right answer.
        var r = service.rank("money back page", List.of("page login password", REFUND), null, null, null);
        Ranked best = r.results().get(0);
        assertThat(best.text()).isEqualTo(REFUND);
        assertThat(best.keywordOverlap()).isZero();
        assertThat(best.keywordRank()).as("by shared words it would have come last").isEqualTo(2);
        assertThat(r.results().get(1).keywordRank()).isEqualTo(1);
        assertThat(r.results().get(1).keywordOverlap()).isEqualTo(0.2);
    }

    @Test
    void everyMeasureGivesTheSameOrderBecauseTheVectorsHaveLengthOne() {
        var cosine = order(service.rank("money back parcel", CORPUS, "cosine", null, null).results());
        assertThat(cosine).containsExactly(REFUND, SHIPPING, PASSWORD);
        assertThat(order(service.rank("money back parcel", CORPUS, "dot", null, null).results())).isEqualTo(cosine);
        var byDistance = service.rank("money back parcel", CORPUS, "euclidean", null, null);
        assertThat(order(byDistance.results())).isEqualTo(cosine);
        assertThat(byDistance.results().get(0).euclidean()).as("the closest has the SMALLEST distance").isLessThan(byDistance.results().get(2).euclidean());
        assertThat(model.calls).as("the second and third ranking were answered from the cache").hasSize(1);
        assertThatThrownBy(() -> service.rank("q", CORPUS, "manhattan", null, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aRepeatedRankingPaysOnlyForWhatIsNew() {
        service.rank("money back", CORPUS, null, null, null);
        var second = service.rank("is my parcel late", CORPUS, null, null, null);
        assertThat(second.cacheHits()).as("the three texts were already embedded").isEqualTo(3);
        assertThat(model.calls).as("only the new query was sent").containsExactly(4, 1);
        assertThat(second.inputTokens()).isEqualTo(4);
    }

    // ------------------------------------------------------------------ batching

    @Test
    void batchingGivesTheSameVectorsInOneRequestInsteadOfOnePerText() {
        var b = service.batch(CORPUS, null);
        assertThat(b.texts()).isEqualTo(3);
        assertThat(b.batched().providerCalls()).isEqualTo(1);
        assertThat(b.oneByOne().providerCalls()).isEqualTo(3);
        assertThat(b.batched().inputTokens()).as("same texts, same tokens: batching saves round trips, not tokens").isEqualTo(b.oneByOne().inputTokens());
        assertThat(b.sameVectors()).isTrue();
        assertThat(model.calls).containsExactly(3, 1, 1, 1);
        assertThat(w.cached.stats().entries()).as("the demonstration bypasses the cache").isZero();
        assertThatThrownBy(() -> service.batch(List.of("one"), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.batch(java.util.Collections.nCopies(21, "x"), null)).isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ shorter vectors

    @Test
    void theDimensionReportComparesEachSizeWithTheFullOne() {
        var d = service.dimensions("money back", CORPUS, List.of(16, 8), null);
        assertThat(d.fullDimensions()).isEqualTo(16);
        assertThat(d.rows()).extracting(r -> r.dimensions()).as("smallest first, the full size last, listed once").containsExactly(8, 16);
        assertThat(d.rows().get(0).bytesPerVector()).isEqualTo(32);
        assertThat(d.rows().get(1).bytesPerVector()).isEqualTo(64);
        assertThat(d.rows().get(1).sameOrderAsFull()).isTrue();
        assertThat(d.rows().get(0).sameTopAsFull()).as("this model keeps its meaning in the first 8 numbers, so it survives the cut").isTrue();
        assertThat(d.rows().get(0).order().get(0)).isEqualTo(REFUND);
        assertThat(model.calls).as("one request per size").hasSize(2);
    }

    @Test
    void cuttingAwayTheNumbersThatCarriedTheMeaningChangesTheResult() {
        // fake-large keeps its meaning at the END, so a short vector loses it: every text becomes a zero vector.
        var d = service.dimensions("money back", CORPUS, List.of(8), "fake-large");
        assertThat(d.rows().get(0).dimensions()).isEqualTo(8);
        assertThat(d.rows().get(0).topScore()).as("nothing left to compare").isZero();
        assertThat(d.rows().get(1).dimensions()).isEqualTo(32);
        assertThat(d.rows().get(1).topScore()).isGreaterThan(0.5);
    }

    @Test
    void sizesAreCheckedBeforeAnythingIsSent() {
        assertThatThrownBy(() -> service.dimensions("q", CORPUS, List.of(), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.dimensions("q", CORPUS, List.of(8, 9, 10, 11, 12), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.dimensions("q", CORPUS, List.of(99), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.dimensions("q", java.util.Collections.nCopies(21, "x"), List.of(8), null)).as("one model call per size, so a short list")
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("2 to 20");
        assertThatThrownBy(() -> service.dimensions("q", CORPUS, java.util.Arrays.asList(8, null), null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(model.calls).isEmpty();
    }

    // ------------------------------------------------------------------ groups

    @Test
    void groupingFindsTextsThatSayTheSameThing() {
        var g = service.groups(List.of("refund money", "password reset", "money back", "login password"), 0.9, null);
        assertThat(g.groups()).containsExactly(List.of("refund money", "money back"), List.of("password reset", "login password"));
        assertThat(g.pairs()).hasSize(2);
        assertThat(g.matrix()).as("every text against every text").hasSize(4).allSatisfy(row -> assertThat(row).hasSize(4));
        assertThat(g.matrix().get(0).get(0)).as("a text compared with itself").isCloseTo(1.0, within(1e-6));
        assertThat(g.matrix().get(0).get(2)).isEqualTo(g.matrix().get(2).get(0));
        assertThat(g.matrix().get(0).get(1)).as("refund and password: unrelated").isZero();
        assertThat(g.closest().cosine()).isCloseTo(1.0, within(1e-6));
        assertThat(model.calls).containsExactly(4);
    }

    @Test
    void theThresholdDecidesAndDuplicatesInTheRequestCountOnce() {
        var texts = List.of("refund", "password", "refund");
        assertThat(service.groups(texts, 0.5, null).groups()).containsExactly(List.of("refund"), List.of("password"));
        assertThat(service.groups(texts, -1.0, null).groups()).hasSize(1);
        assertThat(service.groups(texts, null, null).threshold()).isEqualTo(0.6);
        assertThatThrownBy(() -> service.groups(List.of("same", "same"), 0.5, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("different");
        assertThatThrownBy(() -> service.groups(texts, 2.0, null)).isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ free

    @Test
    void theGeometryEndpointNeedsNoModel() {
        var m = service.math(List.of(3.0, 4.0), List.of(6.0, 8.0));
        assertThat(m.dimensions()).isEqualTo(2);
        assertThat(m.normA()).isEqualTo(5.0);
        assertThat(m.normB()).isEqualTo(10.0);
        assertThat(m.cosine()).isCloseTo(1.0, within(1e-9));
        assertThat(m.dot()).isEqualTo(50.0);
        assertThat(m.euclidean()).isEqualTo(5.0);
        assertThatThrownBy(() -> service.math(List.of(1.0), List.of(1.0, 2.0))).isInstanceOf(IllegalArgumentException.class);
        assertThat(model.calls).isEmpty();
    }

    @Test
    void settingsAndCacheFiguresAreReported() {
        var s = service.settings();
        assertThat(s.defaultModel()).isEqualTo("fake-small");
        assertThat(s.models()).containsEntry("fake-small", 16).containsEntry("fake-large", 32);
        assertThat(s.measures()).containsExactly("cosine", "dot", "euclidean");
        service.vector("refund", null, null, null);
        service.vector("refund", null, null, null);
        assertThat(service.cacheStats().entries()).isEqualTo(1);
        assertThat(service.cacheStats().hits()).isEqualTo(1);
        assertThat(service.cacheStats().misses()).isEqualTo(1);
        assertThat(service.clearCache().entries()).isZero();
        assertThat(service.vector("refund", null, null, null).cached()).isFalse();
    }

    @Test
    void aProviderFailureIsPassedOnAndNothingIsCached() {
        model.failure = new IllegalStateException("401 from provider");
        assertThatThrownBy(() -> service.compare("a", "b", null, null)).hasMessage("401 from provider");
        assertThat(w.cached.stats().entries()).isZero();
    }
}
