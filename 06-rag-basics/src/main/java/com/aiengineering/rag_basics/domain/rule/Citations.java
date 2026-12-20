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
    /** One bracket holding one number or several: [1], [1, 2], [1;2], [1-3]. Four digits or more is not a passage number. */
    private static final Pattern BRACKET = Pattern.compile("\\[\\s*(\\d{1,3}(?:\\s*[,;\u2013-]\\s*\\d{1,3})*)\\s*]");
    private static final Pattern RANGE = Pattern.compile("(\\d{1,3})\\s*[\u2013-]\\s*(\\d{1,3})");

    private Citations() {}

    /** The distinct numbers in square brackets, in the order they first appear. A model also writes "[1, 2]" and "[1-3]"; those count too. */
    public static List<Integer> numbers(String answer) {
        Set<Integer> seen = new LinkedHashSet<>();
        Matcher bracket = BRACKET.matcher(answer == null ? "" : answer);
        while (bracket.find()) {
            for (String part : bracket.group(1).split("[,;]")) {
                Matcher range = RANGE.matcher(part.strip());
                if (range.matches()) {
                    int from = Integer.parseInt(range.group(1));
                    int to = Integer.parseInt(range.group(2));
                    for (int n = Math.min(from, to); n <= Math.max(from, to); n++) seen.add(n);   // "[1-3]" cites 1, 2 and 3
                } else {
                    seen.add(Integer.parseInt(part.strip()));
                }
            }
        }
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

    /** The agreed sentence appears in the answer. A typographic apostrophe ("don\u2019t") is read as a plain one. */
    public static boolean saysUnknown(String answer) {
        return answer != null && answer.replace('\u2019', '\'').contains(PromptBuilder.UNKNOWN);
    }
}
