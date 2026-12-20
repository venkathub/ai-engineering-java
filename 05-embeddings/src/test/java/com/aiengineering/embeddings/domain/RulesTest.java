package com.aiengineering.embeddings.domain;

import com.aiengineering.embeddings.domain.model.Entry;
import com.aiengineering.embeddings.domain.model.Hit;
import com.aiengineering.embeddings.domain.model.Measure;
import com.aiengineering.embeddings.domain.model.Measures;
import com.aiengineering.embeddings.domain.model.Pair;
import com.aiengineering.embeddings.domain.rule.Groups;
import com.aiengineering.embeddings.domain.rule.Inputs;
import com.aiengineering.embeddings.domain.rule.KeywordOverlap;
import com.aiengineering.embeddings.domain.rule.NearestNeighbours;
import com.aiengineering.embeddings.domain.rule.VectorMath;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** The arithmetic and the limits, with numbers small enough to check by hand. Pure Java. */
class RulesTest {
    private static float[] v(double... xs) {
        float[] out = new float[xs.length];
        for (int i = 0; i < xs.length; i++) out[i] = (float) xs[i];
        return out;
    }

    // ------------------------------------------------------------------ the three measures

    @Test
    void dotNormCosineAndDistanceOnAThreeFourFiveTriangle() {
        assertThat(VectorMath.dot(v(1, 2, 3), v(4, 5, 6))).isEqualTo(32.0);
        assertThat(VectorMath.norm(v(3, 4))).isEqualTo(5.0);
        assertThat(VectorMath.euclidean(v(0, 0), v(3, 4))).isEqualTo(5.0);
        assertThat(VectorMath.cosine(v(1, 0), v(1, 0))).isEqualTo(1.0);
        assertThat(VectorMath.cosine(v(1, 0), v(0, 1))).as("at right angles: unrelated").isEqualTo(0.0);
        assertThat(VectorMath.cosine(v(1, 0), v(-1, 0))).as("opposite").isEqualTo(-1.0);
    }

    @Test
    void cosineIgnoresLengthButDotAndDistanceDoNot() {
        float[] a = v(1, 2), longer = v(10, 20);
        assertThat(VectorMath.cosine(a, longer)).as("same direction, ten times as long").isCloseTo(1.0, within(1e-9));
        assertThat(VectorMath.dot(a, longer)).isEqualTo(50.0);
        assertThat(VectorMath.euclidean(a, longer)).isGreaterThan(20);
    }

    @Test
    void forVectorsOfLengthOneAllThreeMeasuresAgree() {
        float[] a = VectorMath.normalise(v(3, 1, 2)), b = VectorMath.normalise(v(1, 4, 1));
        Measures m = VectorMath.measures(a, b);
        assertThat(VectorMath.norm(a)).isCloseTo(1.0, within(1e-6));
        assertThat(m.dot()).as("length 1: dot IS cosine").isCloseTo(m.cosine(), within(1e-6));
        assertThat(m.euclidean() * m.euclidean()).as("distance squared = 2 - 2 x cosine").isCloseTo(2 - 2 * m.cosine(), within(1e-6));
    }

    @Test
    void aZeroVectorHasNoDirectionAndDifferentSizesCannotBeCompared() {
        assertThat(VectorMath.cosine(v(0, 0), v(1, 2))).isZero();
        assertThat(VectorMath.normalise(v(0, 0))).containsExactly(0f, 0f);
        assertThatThrownBy(() -> VectorMath.cosine(v(1, 2), v(1, 2, 3))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("different models");
        assertThatThrownBy(() -> VectorMath.euclidean(v(1), v(1, 2))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theMeasureDecidesWhatCloserMeans() {
        Measures near = new Measures(0.9, 0.9, 0.4), far = new Measures(0.1, 0.1, 1.3);
        for (Measure m : Measure.values()) assertThat(m.closeness(near)).as(m.wire()).isGreaterThan(m.closeness(far));
        assertThat(Measure.parse(null)).isEqualTo(Measure.COSINE);
        assertThat(Measure.parse(" Euclidean ")).isEqualTo(Measure.EUCLIDEAN);
        assertThat(Measure.names()).containsExactly("cosine", "dot", "euclidean");
        assertThatThrownBy(() -> Measure.parse("manhattan")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cosine");
    }

    // ------------------------------------------------------------------ keywords

    @Test
    void keywordOverlapCountsSharedWordsAndSeesNoMeaning() {
        assertThat(KeywordOverlap.score("the cat sat", "The CAT ran!")).as("2 shared of 4 distinct, case and punctuation ignored").isEqualTo(0.5);
        assertThat(KeywordOverlap.score("How do I get my money back?", "Our refund policy allows returns")).as("same meaning, no shared word").isZero();
        assertThat(KeywordOverlap.score("", "anything")).isZero();
        assertThat(KeywordOverlap.score(null, "anything")).isZero();
        assertThat(KeywordOverlap.score("same words", "words same")).isEqualTo(1.0);
    }

    // ------------------------------------------------------------------ nearest neighbours

    private static final List<Entry> STORED = List.of(new Entry(1, "east", v(1, 0)), new Entry(2, "north-east", v(1, 1)), new Entry(3, "north", v(0, 1)),
            new Entry(4, "west", v(-1, 0)));

    @Test
    void searchKeepsTheClosestKInOrder() {
        List<Hit> hits = NearestNeighbours.top(v(1, 0), STORED, 2, -1);
        assertThat(hits).extracting(Hit::text).containsExactly("east", "north-east");
        assertThat(hits.get(0).score()).isEqualTo(1.0);
        assertThat(hits.get(1).score()).isCloseTo(Math.sqrt(0.5), within(1e-6));
    }

    @Test
    void aMinimumScoreLetsSearchAnswerNothingFound() {
        assertThat(NearestNeighbours.top(v(1, 0), STORED, 10, -1)).as("without a threshold everything comes back, even the opposite").hasSize(4);
        assertThat(NearestNeighbours.top(v(1, 0), STORED, 10, 0.5)).extracting(Hit::text).containsExactly("east", "north-east");
        assertThat(NearestNeighbours.top(v(0, -1), STORED, 10, 0.5)).as("nothing points south").isEmpty();
        assertThat(NearestNeighbours.top(v(1, 0), List.of(), 3, -1)).isEmpty();
    }

    @Test
    void tiesKeepTheOrderInWhichTextsWereAdded() {
        List<Entry> twins = List.of(new Entry(1, "first", v(1, 0)), new Entry(2, "second", v(2, 0)));
        assertThat(NearestNeighbours.top(v(1, 0), twins, 2, -1)).extracting(Hit::text).containsExactly("first", "second");
    }

    // ------------------------------------------------------------------ groups

    @Test
    void textsAtOrAboveTheThresholdShareAGroupAndGroupsChain() {
        List<String> texts = List.of("a", "b", "c", "d");
        List<float[]> vectors = Arrays.asList(v(1, 0), v(1, 0.5), v(1, 1.2), v(-1, 0));
        // a-b 0.894, b-c 0.916, a-c 0.640: with 0.85 a and c are NOT close, but both are close to b
        assertThat(Groups.of(texts, vectors, 0.85)).containsExactly(List.of("a", "b", "c"), List.of("d"));
        assertThat(Groups.of(texts, vectors, 0.95)).as("a high threshold: everything alone").hasSize(4);
        assertThat(Groups.of(texts, vectors, -1)).as("the lowest threshold: one group").containsExactly(texts);
    }

    @Test
    void pairsComeClosestFirst() {
        List<Pair> pairs = Groups.pairs(List.of("a", "b", "c"), Arrays.asList(v(1, 0), v(0, 1), v(1, 0.1)));
        assertThat(pairs).hasSize(3);
        assertThat(pairs.get(0).a()).isEqualTo("a");
        assertThat(pairs.get(0).b()).isEqualTo("c");
        assertThat(pairs.get(2).cosine()).isLessThan(pairs.get(0).cosine());
    }

    // ------------------------------------------------------------------ limits

    @Test
    void textsAreTrimmedAndLimited() {
        assertThat(Inputs.text("  hello  ", "Text")).isEqualTo("hello");
        assertThat(Inputs.text("x".repeat(2000), "Text")).hasSize(2000);
        assertThatThrownBy(() -> Inputs.text(" ", "Query")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Query");
        assertThatThrownBy(() -> Inputs.text("x".repeat(2001), "Text")).isInstanceOf(IllegalArgumentException.class);
        assertThat(Inputs.texts(List.of(" a ", "b"), 1, 50)).containsExactly("a", "b");
        assertThatThrownBy(() -> Inputs.texts(null, 1, 50)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Inputs.texts(List.of("a"), 2, 50)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("2 to 50");
        assertThatThrownBy(() -> Inputs.texts(java.util.Collections.nCopies(51, "a"), 1, 50)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Inputs.texts(Arrays.asList("a", null), 1, 50)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void dimensionsMayBeShorterThanTheModelsButNeverLonger() {
        assertThat(Inputs.dimensions(null, 1536)).isNull();
        assertThat(Inputs.dimensions(256, 1536)).isEqualTo(256);
        assertThat(Inputs.dimensions(1536, 1536)).as("the full size is the same as naming none").isNull();
        assertThatThrownBy(() -> Inputs.dimensions(7, 1536)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Inputs.dimensions(1537, 1536)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("8 to 1536");
    }

    @Test
    void namesTopKScoresAndHandVectorsAreChecked() {
        assertThat(Inputs.name("faq-1_v2")).isEqualTo("faq-1_v2");
        // No dots: a name must never look like a static file (.js, .html, .css, .ico), which the access filter treats differently.
        for (String bad : new String[]{"", "a b", "a/b", "../x", ".", "notes.js", "page.html", "v1.2", "x".repeat(65)}) assertThatThrownBy(() -> Inputs.name(bad)).isInstanceOf(IllegalArgumentException.class);
        assertThat(Inputs.topK(null)).isEqualTo(3);
        assertThatThrownBy(() -> Inputs.topK(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Inputs.topK(51)).isInstanceOf(IllegalArgumentException.class);
        assertThat(Inputs.score(null, 0.6, "Threshold")).isEqualTo(0.6);
        assertThatThrownBy(() -> Inputs.score(1.1, 0, "Threshold")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Inputs.score(Double.NaN, 0, "Threshold")).isInstanceOf(IllegalArgumentException.class);
        assertThat(Inputs.handVector(List.of(1.0, 2.5), "Vector a")).containsExactly(1f, 2.5f);
        assertThatThrownBy(() -> Inputs.handVector(List.of(), "Vector a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Inputs.handVector(Arrays.asList(1.0, null), "Vector a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Inputs.handVector(List.of(Double.POSITIVE_INFINITY), "Vector a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Inputs.handVector(java.util.Collections.nCopies(65, 1.0), "Vector a")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void whatTheModelReturnsMustBeOneVectorPerTextOfTheExpectedSize() {
        Inputs.returned(Arrays.asList(v(1, 2), v(3, 4)), 2, 2, "m");
        assertThatThrownBy(() -> Inputs.returned(Arrays.asList(v(1, 2)), 2, 2, "m")).isInstanceOf(IllegalStateException.class).hasMessageContaining("1 vectors for 2 texts");
        assertThatThrownBy(() -> Inputs.returned(Arrays.asList(v(1, 2), v(1, 2, 3)), 2, 2, "m")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("3 numbers where 2 were expected");
        assertThatThrownBy(() -> Inputs.returned(Arrays.asList(v(1, 2), null), 2, 2, "m")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> Inputs.returned(null, 1, 2, "m")).isInstanceOf(IllegalStateException.class);
    }
}
