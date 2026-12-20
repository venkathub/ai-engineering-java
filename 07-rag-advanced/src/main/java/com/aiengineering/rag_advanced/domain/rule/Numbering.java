package com.aiengineering.rag_advanced.domain.rule;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Rule</b>: which of the ranked chunks become passages of the prompt, and under which number.
 * Chunks are taken in order until {@code topK} different contexts are reached. Two chunks with the same context (two small pieces
 * of one section, with parent-child chunking) share a number: sending the section twice would cost tokens and add nothing.
 */
public final class Numbering {
    private Numbering() {}

    /** One number per given context, in the same order; 0 for a chunk that is not used. */
    public static List<Integer> assign(List<String> contextsInRankOrder, int topK) {
        List<String> taken = new ArrayList<>();
        List<Integer> numbers = new ArrayList<>();
        for (String context : contextsInRankOrder) {
            int at = taken.indexOf(context);
            if (at >= 0) {
                numbers.add(at + 1);
            } else if (taken.size() < topK) {
                taken.add(context);
                numbers.add(taken.size());
            } else {
                numbers.add(0);
            }
        }
        return numbers;
    }
}
