package com.aiengineering.rag_advanced.domain.rule;

import com.aiengineering.rag_advanced.domain.model.Citation;
import com.aiengineering.rag_advanced.domain.model.Passage;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>Rule</b>: reads the passage numbers out of an answer and checks them against the passages that were really in the prompt, as in
 * module 06. A number that was never in the prompt is a made-up reference. Whether a cited passage really supports the sentence is
 * a different question, for evaluation (module 13).
 */
public final class Citations {
    /** One bracket holding one number or several: [1], [1, 2], [1;2], [1-3]. Four digits or more is not a passage number. */
    private static final Pattern BRACKET = Pattern.compile("\\[\\s*(\\d{1,3}(?:\\s*[,;\u2013-]\\s*\\d{1,3})*)\\s*]");
    private static final Pattern RANGE = Pattern.compile("(\\d{1,3})\\s*[\u2013-]\\s*(\\d{1,3})");

    private Citations() {}

    /** The distinct numbers in square brackets, in the order they first appear. */
    public static List<Integer> numbers(String answer) {
        Set<Integer> seen = new LinkedHashSet<>();
        Matcher bracket = BRACKET.matcher(answer == null ? "" : answer);
        while (bracket.find()) {
            for (String part : bracket.group(1).split("[,;]")) {
                Matcher range = RANGE.matcher(part.strip());
                if (range.matches()) {
                    int from = Integer.parseInt(range.group(1));
                    int to = Integer.parseInt(range.group(2));
                    for (int n = Math.min(from, to); n <= Math.max(from, to); n++) seen.add(n);
                } else {
                    seen.add(Integer.parseInt(part.strip()));
                }
            }
        }
        return List.copyOf(seen);
    }

    public static List<Citation> known(String answer, List<Passage> passages) {
        List<Citation> known = new ArrayList<>();
        for (int n : numbers(answer)) {
            for (Passage p : passages) if (p.number() == n) known.add(new Citation(n, p.source(), p.index()));
        }
        return known;
    }

    public static List<Integer> unknown(String answer, List<Passage> passages) {
        return numbers(answer).stream().filter(n -> passages.stream().noneMatch(p -> p.number() == n)).toList();
    }

    public static boolean saysUnknown(String answer) {
        return answer != null && answer.replace('\u2019', '\'').contains(PromptBuilder.UNKNOWN);
    }
}
