package com.aiengineering.rag_advanced.domain.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything one retrieval did.
 *
 * @param question           the question as it was asked
 * @param searched           the question as it was searched: different from {@code question} when the rewrite step changed it
 * @param queries            every wording that was searched; more than one when expansion was on
 * @param candidates         every chunk any search returned, used ones first, with its place at each stage
 * @param used               how many passages go into the prompt
 * @param helperCalls        chat-model calls made to retrieve (rewrite, expand, rerank), before any answer is written
 * @param embeddingCalls     embedding calls made for the searches
 */
public record Retrieval(String tenant, String question, String searched, String mode, List<String> queries, List<Candidate> candidates, int used,
                        List<Step> steps, int helperCalls, int helperInputTokens, int helperOutputTokens, int embeddingCalls) {
    public Retrieval {
        queries = List.copyOf(queries);
        candidates = List.copyOf(candidates);
        steps = List.copyOf(steps);
    }

    /** The passages of the prompt, in number order. Chunks that share a number (same section) give one passage. */
    public List<Passage> passages() {
        List<Passage> out = new ArrayList<>();
        for (Candidate c : candidates) {
            if (c.used() && out.stream().noneMatch(p -> p.number() == c.number())) out.add(new Passage(c.number(), c.source(), c.index(), c.section(), c.context()));
        }
        out.sort(java.util.Comparator.comparingInt(Passage::number));
        return out;
    }
}
