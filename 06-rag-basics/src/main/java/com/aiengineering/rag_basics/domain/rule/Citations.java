package com.aiengineering.rag_basics.domain.rule;

import com.aiengineering.rag_basics.domain.model.Citation;
import com.aiengineering.rag_basics.domain.model.Hit;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>Rule</b>: reads the passage numbers out of an answer and checks them against the passages that were really in the prompt.
 * A model can write "[7]" when only three passages were sent; the answer then looks sourced and is not. Checking is cheap, so it is always done.
 * What this cannot tell is whether a cited passage really says what the answer claims: that needs evaluation (module 13).
 */
public final class Citations {
    private static final Pattern NUMBER = Pattern.compile("\\[(\\d{1,3})]");

    private Citations() {}

    /** The distinct numbers in square brackets, in the order they first appear. */
    public static List<Integer> numbers(String answer) {
        Set<Integer> seen = new LinkedHashSet<>();
        Matcher m = NUMBER.matcher(answer == null ? "" : answer);
        while (m.find()) seen.add(Integer.parseInt(m.group(1)));
        return List.copyOf(seen);
    }

    /** The cited numbers that stand for a passage of the prompt. */
    public static List<Citation> known(String answer, List<Hit> used) {
        List<Citation> known = new ArrayList<>();
        for (int n : numbers(answer)) {
            for (Hit h : used) if (h.number() == n) known.add(new Citation(n, h.source(), h.index()));
        }
        return known;
    }

    /** The cited numbers that were never in the prompt. */
    public static List<Integer> unknown(String answer, List<Hit> used) {
        return numbers(answer).stream().filter(n -> used.stream().noneMatch(h -> h.number() == n)).toList();
    }

    public static boolean saysUnknown(String answer) {
        return answer != null && answer.contains(PromptBuilder.UNKNOWN);
    }
}
