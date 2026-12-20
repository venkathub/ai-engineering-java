package com.aiengineering.embeddings.application;

import com.aiengineering.embeddings.domain.model.EmbedOptions;
import com.aiengineering.embeddings.support.FakeEmbedder;
import com.aiengineering.embeddings.support.Wiring;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The cache: what counts as the same vector, what is sent, and what is forgotten. */
class CachedEmbedderTest {
    static final EmbedOptions SMALL = new EmbedOptions("fake-small", null);

    @Test
    void onlyTheTextsNotSeenBeforeAreSentAndTheyGoTogether() {
        var model = new FakeEmbedder();
        var cache = new Wiring(model).cached;
        cache.embed(List.of("refund", "password"), SMALL, true);
        var e = cache.embed(List.of("refund", "cat", "password", "dog"), SMALL, true);
        assertThat(model.calls).as("second request: only cat and dog, in one go").containsExactly(2, 2);
        assertThat(e.cacheHits()).isEqualTo(2);
        assertThat(e.inputTokens()).as("tokens of what was sent, not of everything").isEqualTo(2);
        assertThat(e.vectors()).as("one vector per text, in the caller's order").hasSize(4);
        assertThat(e.vectors().get(0)[0]).as("refund is on axis 0").isEqualTo(1f);
        assertThat(e.vectors().get(1)[3]).as("cat is on axis 3").isEqualTo(1f);
        assertThat(e.vectors().get(2)[1]).as("password is on axis 1").isEqualTo(1f);
    }

    @Test
    void aFullHitMakesNoProviderRequestAtAll() {
        var model = new FakeEmbedder();
        var cache = new Wiring(model).cached;
        cache.embed(List.of("refund"), SMALL, true);
        var e = cache.embed(List.of("refund"), SMALL, true);
        assertThat(e.providerCalls()).isZero();
        assertThat(e.inputTokens()).isZero();
        assertThat(e.dimensions()).isEqualTo(16);
        assertThat(model.calls).hasSize(1);
    }

    @Test
    void aTextRepeatedInsideOneRequestIsPaidForOnce() {
        var model = new FakeEmbedder();
        var e = new Wiring(model).cached.embed(List.of("refund", "refund", "refund"), SMALL, true);
        assertThat(model.calls).containsExactly(1);
        assertThat(e.vectors()).hasSize(3);
    }

    @Test
    void modelAndSizeArePartOfTheKey() {
        var model = new FakeEmbedder();
        var cache = new Wiring(model).cached;
        cache.embed(List.of("refund"), SMALL, true);
        assertThat(cache.embed(List.of("refund"), new EmbedOptions("fake-large", null), true).vectors().get(0)).hasSize(32);
        assertThat(cache.embed(List.of("refund"), new EmbedOptions("fake-small", 8), true).vectors().get(0)).hasSize(8);
        assertThat(model.calls).as("same text, three spaces: three requests").hasSize(3);
    }

    @Test
    void theLeastRecentlyUsedVectorIsDroppedAtTheLimit() {
        var model = new FakeEmbedder();
        var cache = new Wiring(model, 2).cached;
        cache.embed(List.of("refund"), SMALL, true);
        cache.embed(List.of("password"), SMALL, true);
        cache.embed(List.of("refund"), SMALL, true);        // refund is now the most recently used
        cache.embed(List.of("cat"), SMALL, true);           // password, the oldest, is dropped
        assertThat(cache.stats().entries()).isEqualTo(2);
        cache.embed(List.of("refund"), SMALL, true);
        assertThat(model.calls).as("refund is still cached").hasSize(3);
        cache.embed(List.of("password"), SMALL, true);
        assertThat(model.calls).as("password had to be embedded again").hasSize(4);
    }

    @Test
    void switchedOffOrSizedZeroEverythingGoesToTheProviderAndNothingIsKept() {
        var model = new FakeEmbedder();
        var cache = new Wiring(model).cached;
        cache.embed(List.of("refund"), SMALL, false);
        cache.embed(List.of("refund"), SMALL, false);
        assertThat(model.calls).hasSize(2);
        assertThat(cache.stats().entries()).isZero();

        var none = new Wiring(model, 0).cached;
        none.embed(List.of("refund"), SMALL, true);
        none.embed(List.of("refund"), SMALL, true);
        assertThat(model.calls).hasSize(4);
    }

    @Test
    void clearingEmptiesTheCacheAndItsCounters() {
        var cache = new Wiring(new FakeEmbedder()).cached;
        cache.embed(List.of("refund", "password"), SMALL, true);
        cache.embed(List.of("refund"), SMALL, true);
        assertThat(cache.stats().hits()).isEqualTo(1);
        assertThat(cache.stats().misses()).isEqualTo(2);
        assertThat(cache.clear()).isEqualTo(2);
        assertThat(cache.stats().entries()).isZero();
        assertThat(cache.stats().hits()).isZero();
    }

    @Test
    void aVectorOfTheWrongSizeIsRefusedAndNeverCached() {
        // A provider that ignores the requested size: it always answers with the full 16 numbers.
        var ignoresSize = new FakeEmbedder() {
            @Override
            public com.aiengineering.embeddings.domain.model.Embedded embed(List<String> texts, EmbedOptions o) {
                return super.embed(texts, new EmbedOptions(o.model(), null));
            }
        };
        var cache = new Wiring(ignoresSize).cached;
        var shortSize = new EmbedOptions("fake-small", 8);
        assertThatThrownBy(() -> cache.embed(List.of("refund"), shortSize, true)).isInstanceOf(IllegalStateException.class).hasMessageContaining("16 numbers where 8 were expected");
        assertThatThrownBy(() -> cache.embed(List.of("refund"), shortSize, false)).as("checked with the cache off too").isInstanceOf(IllegalStateException.class);
        assertThat(cache.stats().entries()).as("nothing of the wrong size was kept").isZero();
        assertThat(cache.stats().misses()).as("a failed call is not counted").isZero();
    }

    @Test
    void aFailedProviderCallLeavesTheFiguresAsTheyWereAndARepeatedTextIsOneMiss() {
        var model = new FakeEmbedder();
        var cache = new Wiring(model).cached;
        cache.embed(List.of("refund", "refund"), SMALL, true);
        assertThat(cache.stats().misses()).as("sent once, counted once").isEqualTo(1);
        model.failure = new IllegalStateException("rate limited");
        assertThatThrownBy(() -> cache.embed(List.of("refund", "password"), SMALL, true)).hasMessage("rate limited");
        assertThat(cache.stats().misses()).isEqualTo(1);
        assertThat(cache.stats().hits()).isZero();
        assertThat(cache.stats().entries()).isEqualTo(1);
    }
}
