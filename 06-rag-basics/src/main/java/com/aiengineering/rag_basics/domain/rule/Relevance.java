package com.aiengineering.rag_basics.domain.rule;

import com.aiengineering.rag_basics.domain.model.Hit;
import com.aiengineering.rag_basics.domain.model.Retrieval;
import com.aiengineering.rag_basics.domain.model.Scored;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Rule</b>: which of the closest chunks are good enough to show the model.
 * <ul>
 *   <li><b>Top k alone is not enough</b>: a store always has a "closest" chunk, even for a question about something it holds nothing on.
 *       Without a minimum score, that unrelated chunk goes into the prompt and invites a made-up answer.</li>
 *   <li><b>The threshold</b>: a chunk is used when its score is at least the threshold. Too high and real answers are thrown away
 *       ("I don't know" for a question the documents do answer); too low and noise gets in. The right value depends on the embedding
 *       model, so it is found by looking at scores, which is why the chunks below it are returned too, marked as not used.</li>
 * </ul>
 */
public final class Relevance {
    private Relevance() {}

    public static Retrieval judge(String question, int topK, double threshold, List<Scored> nearest) {
        List<Hit> hits = new ArrayList<>();
        int used = 0;
        for (Scored s : nearest) {
            boolean use = s.score() >= threshold;
            if (use) used++;
            hits.add(new Hit(use ? used : 0, s.chunk().source(), s.chunk().index(), s.score(), use, s.chunk().text()));
        }
        return new Retrieval(question, topK, threshold, used, hits);
    }
}
