package com.aiengineering.embeddings.domain.rule;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * What search was before embeddings: count shared words. Shared words divided by all distinct words of both texts (Jaccard), 0 to 1.
 * <ul>
 *   <li><b>Why it is here</b>: as the contrast. "How do I get my money back?" and "Our refund policy allows returns" share no word, so this
 *       scores 0, while their vectors are close.</li>
 *   <li><b>Where it still wins</b>: exact names, codes and numbers ("INV-2041"). Real search often combines both (module 07).</li>
 * </ul>
 */
public final class KeywordOverlap {
    private KeywordOverlap() {}

    public static double score(String a, String b) {
        Set<String> wa = words(a), wb = words(b);
        if (wa.isEmpty() || wb.isEmpty()) return 0;
        Set<String> shared = new HashSet<>(wa);
        shared.retainAll(wb);
        Set<String> all = new HashSet<>(wa);
        all.addAll(wb);
        return (double) shared.size() / all.size();
    }

    static Set<String> words(String text) {
        Set<String> out = new HashSet<>();
        if (text == null) return out;
        for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) if (!w.isEmpty()) out.add(w);
        return out;
    }
}
