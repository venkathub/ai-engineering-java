package com.aiengineering.rag_advanced.support;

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
 * means "refund", but it is enough to test everything around the model. Like the real model as this module configures it
 * ({@code metadata-mode: none}), it embeds the text of a document only, not its metadata.
 */
public class FakeEmbeddingModel implements EmbeddingModel {
    public static final int DIMENSIONS = 1536;
    private static final Set<String> SMALL = Set.of("the", "a", "an", "of", "to", "is", "are", "do", "i", "you", "how", "what", "for", "in", "on", "and", "or",
            "it", "be", "can", "my", "we", "our", "your", "have", "long", "does", "at", "by", "from", "with", "not", "that", "this", "get", "every");

    /** Every request that reached the model, as its list of texts. */
    public final List<List<String>> calls = new ArrayList<>();
    /** Set to make the next calls fail like a provider error. */
    public RuntimeException failure;
    /** When above 0: the text with this running number (1 = the first text ever embedded) fails, so a batch can break in the middle. */
    public int failOnText;
    /** False takes away the part every vector shares, so two texts without a common word score exactly 0. */
    public boolean sharedPart = true;
    private int textsSeen;

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        if (failure != null) throw failure;
        calls.add(List.copyOf(request.getInstructions()));
        List<Embedding> out = new ArrayList<>();
        int i = 0;
        for (String text : request.getInstructions()) {
            if (++textsSeen == failOnText) throw new IllegalStateException("rate limited on text " + textsSeen);
            out.add(new Embedding(vector(text, sharedPart), i++));
        }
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
        return vector(text, true);
    }

    public static float[] vector(String text, boolean sharedPart) {
        float[] v = new float[DIMENSIONS];
        if (sharedPart) v[0] = 0.5f;   // every text shares a little with every other, as with a real model: unrelated texts score low, never exactly 0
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
