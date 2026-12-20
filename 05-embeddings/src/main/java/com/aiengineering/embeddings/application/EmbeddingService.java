package com.aiengineering.embeddings.application;

import com.aiengineering.embeddings.domain.model.BatchReport;
import com.aiengineering.embeddings.domain.model.CacheStats;
import com.aiengineering.embeddings.domain.model.CallCost;
import com.aiengineering.embeddings.domain.model.Comparison;
import com.aiengineering.embeddings.domain.model.DimensionReport;
import com.aiengineering.embeddings.domain.model.DimensionRow;
import com.aiengineering.embeddings.domain.model.EmbedOptions;
import com.aiengineering.embeddings.domain.model.Embedded;
import com.aiengineering.embeddings.domain.model.Grouping;
import com.aiengineering.embeddings.domain.model.MathView;
import com.aiengineering.embeddings.domain.model.Measure;
import com.aiengineering.embeddings.domain.model.Measures;
import com.aiengineering.embeddings.domain.model.Pair;
import com.aiengineering.embeddings.domain.model.Ranked;
import com.aiengineering.embeddings.domain.model.Ranking;
import com.aiengineering.embeddings.domain.model.Settings;
import com.aiengineering.embeddings.domain.model.VectorView;
import com.aiengineering.embeddings.domain.port.Embedder;
import com.aiengineering.embeddings.domain.rule.Groups;
import com.aiengineering.embeddings.domain.rule.Inputs;
import com.aiengineering.embeddings.domain.rule.KeywordOverlap;
import com.aiengineering.embeddings.domain.rule.VectorMath;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The use cases of this module: look at a vector, compare two texts, rank many, and measure what batching and shorter vectors cost.
 * <ul>
 *   <li><b>The pattern in every method</b>: check the input, embed (through {@link CachedEmbedder}), then do plain arithmetic on the
 *       vectors. The model is called once per request at most, except where a method exists to show the opposite.</li>
 *   <li><b>No chat model anywhere</b>: an embedding call returns numbers, not text. It has input tokens and no output tokens.</li>
 *   <li>Storing vectors and searching them is {@link IndexService}.</li>
 * </ul>
 */
@Service
public class EmbeddingService {
    /** How many numbers of a vector are shown. Nobody reads 1536 of them. */
    static final int PREVIEW = 8;
    /** Batching is shown on a small list: each text is embedded twice, and the one-by-one half makes one request per text. */
    static final int BATCH_MAX = 20;
    static final int SIZES_MAX = 4;

    private final CachedEmbedder cached;
    private final Embedder embedder;
    private final EmbeddingDefaults defaults;

    public EmbeddingService(CachedEmbedder cached, Embedder embedder, EmbeddingDefaults defaults) {
        this.cached = cached;
        this.embedder = embedder;
        this.defaults = defaults;
    }

    /** One text as a vector. Costs one embedding call, or nothing when the vector is cached. */
    public VectorView vector(String text, String model, Integer dimensions, Boolean cache) {
        String clean = Inputs.text(text, "Text");
        EmbedOptions options = defaults.options(model, dimensions);
        Embedded e = cached.embed(List.of(clean), options, !Boolean.FALSE.equals(cache));
        float[] v = e.vectors().get(0);
        List<Float> first = new ArrayList<>();
        for (int i = 0; i < Math.min(PREVIEW, v.length); i++) first.add(v[i]);
        return new VectorView(clean, e.model(), v.length, VectorMath.norm(v), first, v.length * Float.BYTES, e.inputTokens(), e.cacheHits() == 1);
    }

    /** Two texts, by meaning and by shared words. One embedding call carries both. */
    public Comparison compare(String a, String b, String model, Integer dimensions) {
        String ca = Inputs.text(a, "Text a"), cb = Inputs.text(b, "Text b");
        EmbedOptions options = defaults.options(model, dimensions);
        Embedded e = cached.embed(List.of(ca, cb), options, true);
        Measures m = VectorMath.measures(e.vectors().get(0), e.vectors().get(1));
        return new Comparison(ca, cb, e.model(), e.dimensions(), m.cosine(), m.dot(), m.euclidean(), KeywordOverlap.score(ca, cb), e.inputTokens(), e.cacheHits());
    }

    /**
     * Ranks the texts by closeness to the query. The query and all texts travel in ONE embedding call. Each result also carries the place it
     * would have if only shared words counted, to show what meaning finds that keywords miss.
     */
    public Ranking rank(String query, List<String> texts, String measure, String model, Integer dimensions) {
        String q = Inputs.text(query, "Query");
        List<String> clean = Inputs.texts(texts, 1, Inputs.TEXTS_MAX);
        Measure by = Measure.parse(measure);
        EmbedOptions options = defaults.options(model, dimensions);
        Embedded e = embedAll(q, clean, options);
        return new Ranking(q, e.model(), e.dimensions(), by.wire(), ranked(q, clean, e, by), e.inputTokens(), e.providerCalls(), e.cacheHits());
    }

    /**
     * The same texts embedded twice, cache off: once in one request, once with a request per text. The vectors are the same; the number of
     * round trips is not. Costs the texts' tokens twice.
     */
    public BatchReport batch(List<String> texts, String model) {
        List<String> clean = Inputs.texts(texts, 2, BATCH_MAX);
        EmbedOptions options = defaults.options(model, null);

        long t0 = System.nanoTime();
        Embedded together = embedder.embed(clean, options);
        long batchedMs = (System.nanoTime() - t0) / 1_000_000;

        long t1 = System.nanoTime();
        List<float[]> single = new ArrayList<>();
        int tokens = 0, calls = 0;
        for (String text : clean) {
            Embedded one = embedder.embed(List.of(text), options);
            single.add(one.vectors().get(0));
            tokens += one.inputTokens();
            calls += one.providerCalls();
        }
        long singleMs = (System.nanoTime() - t1) / 1_000_000;

        boolean same = true;
        for (int i = 0; i < clean.size(); i++) same &= VectorMath.cosine(together.vectors().get(i), single.get(i)) > 0.9999;
        return new BatchReport(clean.size(), together.model(), new CallCost(together.providerCalls(), batchedMs, together.inputTokens()),
                new CallCost(calls, singleMs, tokens), same);
    }

    /**
     * The same ranking at several vector sizes. A shorter vector needs less storage and compares faster; this shows whether it still puts
     * the texts in the same order as the full size. One embedding call per size (the full size is always included as the reference).
     */
    public DimensionReport dimensions(String query, List<String> texts, List<Integer> sizes, String model) {
        String q = Inputs.text(query, "Query");
        List<String> clean = Inputs.texts(texts, 2, Inputs.TEXTS_MAX);
        EmbedOptions full = defaults.options(model, null);
        int fullSize = defaults.fullDimensions(full.model());
        if (sizes == null || sizes.isEmpty() || sizes.size() > SIZES_MAX) throw new IllegalArgumentException("Sizes must be a list of 1 to " + SIZES_MAX + " vector sizes.");
        Set<Integer> wanted = new LinkedHashSet<>();
        for (Integer s : sizes) {
            if (s == null) throw new IllegalArgumentException("Sizes must be numbers.");
            Integer checked = Inputs.dimensions(s, fullSize);
            wanted.add(checked == null ? fullSize : checked);
        }
        wanted.remove(fullSize);

        Embedded reference = embedAll(q, clean, full);
        List<String> fullOrder = ranked(q, clean, reference, Measure.COSINE).stream().map(Ranked::text).toList();
        List<DimensionRow> rows = new ArrayList<>();
        for (int size : wanted.stream().sorted().toList()) {
            Embedded e = embedAll(q, clean, new EmbedOptions(full.model(), size));
            rows.add(row(q, clean, e, fullOrder));
        }
        rows.add(row(q, clean, reference, fullOrder));
        return new DimensionReport(q, full.model(), fullSize, rows);
    }

    /** Compares every text with every other (the grid), groups them by a similarity threshold and lists the pairs at or above it. One embedding call. */
    public Grouping groups(List<String> texts, Double threshold, String model) {
        List<String> clean = List.copyOf(new LinkedHashSet<>(Inputs.texts(texts, 2, Inputs.TEXTS_MAX)));   // a text listed twice is one text
        if (clean.size() < 2) throw new IllegalArgumentException("Texts must hold at least 2 different entries.");
        double t = Inputs.score(threshold, 0.6, "Threshold");
        EmbedOptions options = defaults.options(model, null);
        Embedded e = cached.embed(clean, options, true);
        List<Pair> pairs = Groups.pairs(clean, e.vectors());
        return new Grouping(t, e.model(), clean, Groups.matrix(e.vectors()), Groups.of(clean, e.vectors(), t), pairs.stream().filter(p -> p.cosine() >= t).toList(), pairs.get(0),
                e.inputTokens(), e.cacheHits());
    }

    /** Free: the three measures for two vectors typed in by hand. No model, no key. */
    public MathView math(List<Double> a, List<Double> b) {
        float[] va = Inputs.handVector(a, "Vector a"), vb = Inputs.handVector(b, "Vector b");
        Measures m = VectorMath.measures(va, vb);
        return new MathView(va.length, VectorMath.norm(va), VectorMath.norm(vb), m.cosine(), m.dot(), m.euclidean());
    }

    public CacheStats cacheStats() {
        return cached.stats();
    }

    public CacheStats clearCache() {
        cached.clear();
        return cached.stats();
    }

    public Settings settings() {
        return new Settings(defaults.model(), defaults.models(), Measure.names(), Inputs.TEXT_MAX, Inputs.TEXTS_MAX, Inputs.DIMENSIONS_MIN,
                defaults.maxIndexes(), defaults.maxItemsPerIndex(), defaults.cacheMaxEntries());
    }

    // ------------------------------------------------------------------ shared steps

    /** Query first, then the texts, in one request. */
    private Embedded embedAll(String query, List<String> texts, EmbedOptions options) {
        List<String> all = new ArrayList<>(texts.size() + 1);
        all.add(query);
        all.addAll(texts);
        return cached.embed(all, options, true);
    }

    private static List<Ranked> ranked(String query, List<String> texts, Embedded e, Measure by) {
        float[] q = e.vectors().get(0);
        record Scored(String text, Measures m, double keywords) {}
        List<Scored> scored = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) scored.add(new Scored(texts.get(i), VectorMath.measures(q, e.vectors().get(i + 1)), KeywordOverlap.score(query, texts.get(i))));

        List<Scored> byKeywords = new ArrayList<>(scored);
        byKeywords.sort(Comparator.comparingDouble(Scored::keywords).reversed());   // a stable sort: ties keep the caller's order
        List<Scored> byMeaning = new ArrayList<>(scored);
        byMeaning.sort(Comparator.comparingDouble((Scored s) -> by.closeness(s.m())).reversed());

        List<Ranked> out = new ArrayList<>();
        for (int i = 0; i < byMeaning.size(); i++) {
            Scored s = byMeaning.get(i);
            out.add(new Ranked(s.text(), s.m().cosine(), s.m().dot(), s.m().euclidean(), s.keywords(), i + 1, byKeywords.indexOf(s) + 1));
        }
        return out;
    }

    private static DimensionRow row(String query, List<String> texts, Embedded e, List<String> fullOrder) {
        List<Ranked> r = ranked(query, texts, e, Measure.COSINE);
        List<String> order = r.stream().map(Ranked::text).toList();
        return new DimensionRow(e.dimensions(), e.dimensions() * Float.BYTES, order, r.get(0).cosine(), order.get(0).equals(fullOrder.get(0)),
                order.equals(fullOrder), e.inputTokens(), e.cacheHits());
    }
}
