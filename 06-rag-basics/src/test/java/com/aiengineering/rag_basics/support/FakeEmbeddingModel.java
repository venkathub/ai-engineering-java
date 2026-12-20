package com.aiengineering.rag_basics.support;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A deterministic stand-in for the embedding model: no key, no network. Every word (small words dropped, endings cut) is counted on its
 * own axis, so two texts are close exactly when they share words. That is cruder than a real model, which also knows that "money back"
 * means "refund", but it is enough to test everything around the model.
 */
public class FakeEmbeddingModel implements EmbeddingModel {
    public static final int DIMENSIONS = 1024;
    private static final Set<String> SMALL = Set.of("the", "a", "an", "of", "to", "is", "are", "do", "i", "you", "how", "what", "for", "in", "on", "and", "or",
            "it", "be", "can", "my", "we", "our", "your", "have", "long", "does", "at", "by", "from", "with", "not", "that", "this", "get", "every");

    /** Every request that reached the model, as its list of texts. */
    public final List<List<String>> calls = new ArrayList<>();
    /** Set to make the next calls fail like a provider error. */
    public RuntimeException failure;

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        if (failure != null) throw failure;
        calls.add(List.copyOf(request.getInstructions()));
        List<Embedding> out = new ArrayList<>();
        int i = 0;
        for (String text : request.getInstructions()) out.add(new Embedding(vector(text), i++));
        return new EmbeddingResponse(out);
    }

    @Override
    public float[] embed(Document document) {
        return call(new EmbeddingRequest(List.of(document.getText()), null)).getResult().getOutput();
    }

    @Override
    public int dimensions() {
        return DIMENSIONS;
    }

    public int textsEmbedded() {
        return calls.stream().mapToInt(List::size).sum();
    }

    public static float[] vector(String text) {
        float[] v = new float[DIMENSIONS];
        v[0] = 0.5f;   // every text shares a little with every other, as with a real model: unrelated texts score low, never exactly 0
        for (String raw : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            String word = stem(raw);
            if (word.isEmpty() || SMALL.contains(word)) continue;
            v[1 + Math.floorMod(word.hashCode(), DIMENSIONS - 1)] += 1f;
        }
        return v;
    }

    private static String stem(String word) {
        for (String ending : List.of("ing", "ed", "s")) {
            if (word.length() > ending.length() + 2 && word.endsWith(ending)) return word.substring(0, word.length() - ending.length());
        }
        return word;
    }
}
