package com.aiengineering.embeddings.support;

import com.aiengineering.embeddings.domain.model.EmbedOptions;
import com.aiengineering.embeddings.domain.model.Embedded;
import com.aiengineering.embeddings.domain.port.Embedder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * An embedder that needs no key and always gives the same vectors. Words of one topic share an axis, so texts about the same thing point the
 * same way even when they share no word: a toy version of what a real model learns. {@code fake-small} has 16 dimensions and uses only the first 8; {@code fake-large} has 32 and
 * keeps its meaning in the LAST 8: the same text, a different space, and nothing left when it is cut short.
 */
public class FakeEmbedder implements Embedder {
    private static final Map<String, Integer> TOPIC = Map.ofEntries(
            Map.entry("refund", 0), Map.entry("money", 0), Map.entry("back", 0), Map.entry("returns", 0), Map.entry("reimburse", 0),
            Map.entry("password", 1), Map.entry("login", 1), Map.entry("reset", 1),
            Map.entry("shipping", 2), Map.entry("delivery", 2), Map.entry("parcel", 2),
            Map.entry("cat", 3), Map.entry("dog", 3), Map.entry("pet", 3));

    /** One entry per provider request: how many texts it carried. */
    public final List<Integer> calls = new ArrayList<>();
    public final List<EmbedOptions> options = new ArrayList<>();
    public RuntimeException failure;

    @Override
    public Embedded embed(List<String> texts, EmbedOptions o) {
        if (failure != null) throw failure;
        calls.add(texts.size());
        options.add(o);
        int full = o.model().equals("fake-large") ? 32 : 16;
        int size = o.dimensions() == null ? full : o.dimensions();
        List<float[]> vectors = new ArrayList<>();
        int tokens = 0;
        for (String text : texts) {
            float[] v = new float[full];
            for (String word : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
                if (word.isEmpty()) continue;
                tokens++;
                int axis = TOPIC.containsKey(word) ? TOPIC.get(word) : 4 + Math.floorMod(word.hashCode(), 4);
                v[o.model().equals("fake-large") ? full - 1 - axis : axis] += 1;
            }
            vectors.add(unit(java.util.Arrays.copyOf(v, size)));
        }
        return new Embedded(vectors, o.model(), size, tokens, 1, 0);
    }

    private static float[] unit(float[] v) {
        double n = 0;
        for (float x : v) n += x * x;
        n = Math.sqrt(n);
        if (n > 0) for (int i = 0; i < v.length; i++) v[i] = (float) (v[i] / n);
        return v;
    }
}
