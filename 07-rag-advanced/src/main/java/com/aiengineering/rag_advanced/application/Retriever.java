package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.Candidate;
import com.aiengineering.rag_advanced.domain.model.Expanded;
import com.aiengineering.rag_advanced.domain.model.Reranked;
import com.aiengineering.rag_advanced.domain.model.Retrieval;
import com.aiengineering.rag_advanced.domain.model.Rewritten;
import com.aiengineering.rag_advanced.domain.model.Scored;
import com.aiengineering.rag_advanced.domain.model.SearchOptions;
import com.aiengineering.rag_advanced.domain.model.Step;
import com.aiengineering.rag_advanced.domain.model.StoredChunk;
import com.aiengineering.rag_advanced.domain.port.ChunkStore;
import com.aiengineering.rag_advanced.domain.rule.Numbering;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The retrieval pipeline: from a question to the passages of the prompt. Every stage is optional except the search, and each one
 * that runs is a line in the API journal and a {@link Step} in the result.
 * <pre>
 *   rewrite   (QueryRewriter)  a follow-up becomes a standalone question      1 chat call, only with history
 *   expand    (QueryExpander)  other wordings of the question                 1 chat call
 *   search    (ChunkStore)     vector and/or keyword, once per wording        1 embedding call per vector search
 *   fuse      (Fuser)          the lists become one, by rank                  free
 *   rerank    (Reranker)       the model scores the candidates                1 chat call
 *   select                     the best topK become numbered passages         free
 * </pre>
 * <ul>
 *   <li><b>Wide, then narrow</b>: each search returns more candidates than the prompt will hold ({@code app.rag.candidates}). The
 *       later stages need something to choose from; only the final few are paid for in the answer call.</li>
 *   <li><b>The threshold</b> drops vector hits that are not similar enough, before the lists are merged. A keyword hit needs no
 *       threshold: it is only returned when it shares a word with the question.</li>
 *   <li><b>The tenant</b> goes into every search. There is no way to search without one.</li>
 * </ul>
 */
@Component
public class Retriever {
    private final ChunkStore store;
    private final QueryRewriter rewriter;
    private final QueryExpander expander;
    private final Fuser fuser;
    private final Reranker reranker;
    private final RagDefaults defaults;

    public Retriever(ChunkStore store, QueryRewriter rewriter, QueryExpander expander, Fuser fuser, Reranker reranker, RagDefaults defaults) {
        this.store = store;
        this.rewriter = rewriter;
        this.expander = expander;
        this.fuser = fuser;
        this.reranker = reranker;
        this.defaults = defaults;
    }

    /** What is known about one chunk while the stages run. */
    private static final class Track {
        final StoredChunk chunk;
        Integer vectorRank;
        Double vectorScore;
        Integer keywordRank;
        Double keywordScore;
        Integer fusedRank;
        Double fusedScore;
        Integer rerankScore;

        Track(StoredChunk chunk) {
            this.chunk = chunk;
        }
    }

    public Retrieval retrieve(SearchOptions o) {
        List<Step> steps = new ArrayList<>();
        int calls = 0;
        int in = 0;
        int out = 0;

        // 1. rewrite
        String searched = o.question();
        if (o.rewrite()) {
            Rewritten r = rewriter.rewrite(o.question(), o.history());
            searched = r.standalone();
            if (r.modelCalled()) {
                calls++;
                in += r.inputTokens();
                out += r.outputTokens();
            }
            steps.add(new Step("rewrite", !r.modelCalled() ? "Skipped: there is no history, so nothing to resolve. No model call."
                    : r.changed() ? "The question was rewritten to stand on its own: " + searched : "The question was kept: the model returned it unchanged, or its reply was empty or longer than " + com.aiengineering.rag_advanced.domain.rule.HelperPrompts.QUERY_MAX + " characters."));
        }

        // 2. expand
        List<String> queries = List.of(searched);
        if (o.expand() > 0) {
            Expanded e = expander.expand(searched, o.expand());
            queries = e.queries();
            calls++;
            in += e.inputTokens();
            out += e.outputTokens();
            steps.add(new Step("expand", queries.size() == 1 ? "The model gave no usable other wording; only the question is searched."
                    : (queries.size() - 1) + " other wording(s) will be searched as well."));
        }

        // 3. search: one list per wording and kind of search
        Map<String, Track> seen = new LinkedHashMap<>();
        List<List<String>> lists = new ArrayList<>();
        int embeddingCalls = 0;
        int belowThreshold = 0;
        for (String query : queries) {
            if (o.mode().usesVectors()) {
                embeddingCalls++;
                List<String> ids = new ArrayList<>();
                for (Scored hit : store.vector(o.tenant(), o.source(), query, defaults.candidates())) {
                    if (hit.score() < o.threshold()) {
                        belowThreshold++;
                        continue;
                    }
                    ids.add(hit.chunk().id());
                    Track t = seen.computeIfAbsent(hit.chunk().id(), id -> new Track(hit.chunk()));
                    if (t.vectorRank == null || ids.size() < t.vectorRank) {
                        t.vectorRank = ids.size();
                        t.vectorScore = hit.score();
                    }
                }
                lists.add(ids);
            }
            if (o.mode().usesKeywords()) {
                List<String> ids = new ArrayList<>();
                for (Scored hit : store.keyword(o.tenant(), o.source(), query, defaults.candidates())) {
                    ids.add(hit.chunk().id());
                    Track t = seen.computeIfAbsent(hit.chunk().id(), id -> new Track(hit.chunk()));
                    if (t.keywordRank == null || ids.size() < t.keywordRank) {
                        t.keywordRank = ids.size();
                        t.keywordScore = hit.score();
                    }
                }
                lists.add(ids);
            }
        }
        steps.add(new Step("search", lists.size() + " " + o.mode().wire() + " list(s) for " + queries.size() + " wording(s) found " + seen.size() + " different chunk(s)"
                + (belowThreshold > 0 ? "; " + belowThreshold + " vector hit(s) were below the threshold of " + o.threshold() + " and dropped." : ".")));

        // 4. fuse
        List<String> order;
        if (lists.size() == 1 || seen.isEmpty()) {
            order = lists.get(0);   // one list needs no merging, and neither do lists that are all empty
        } else {
            Map<String, Double> fused = fuser.fuse(lists);
            order = new ArrayList<>(fused.keySet());
            for (int i = 0; i < order.size(); i++) {
                Track t = seen.get(order.get(i));
                t.fusedRank = i + 1;
                t.fusedScore = fused.get(order.get(i));
            }
            steps.add(new Step("fuse", lists.size() + " lists were merged by rank into one list of " + order.size() + "."));
        }

        // 5. rerank the first few
        List<String> ranked = new ArrayList<>(order.subList(0, Math.min(defaults.candidates(), order.size())));
        List<String> rest = new ArrayList<>(order.subList(ranked.size(), order.size()));
        List<String> dropped = new ArrayList<>();
        if (o.rerank() && !ranked.isEmpty()) {
            Reranked r = reranker.rerank(searched, ranked.stream().map(id -> seen.get(id).chunk.context()).toList());
            calls++;
            in += r.inputTokens();
            out += r.outputTokens();
            if (r.scores() == null) {
                steps.add(new Step("rerank", "The model's reply was not one score per candidate, so the order was kept."));
            } else {
                for (int i = 0; i < ranked.size(); i++) seen.get(ranked.get(i)).rerankScore = r.scores().get(i);
                String firstBefore = ranked.get(0);
                ranked.sort((a, b) -> Integer.compare(seen.get(b).rerankScore, seen.get(a).rerankScore));   // stable: equal scores keep the search order
                for (String id : List.copyOf(ranked)) {
                    if (seen.get(id).rerankScore < defaults.rerankMin()) {
                        ranked.remove(id);
                        dropped.add(id);
                    }
                }
                steps.add(new Step("rerank", (ranked.size() + dropped.size()) + " candidate(s) scored; " + dropped.size() + " below " + defaults.rerankMin()
                        + " dropped" + (ranked.isEmpty() ? "." : ranked.get(0).equals(firstBefore) ? "; the first place did not change." : "; a different chunk is first now.")));
            }
        }

        // 6. select and number
        List<Integer> numbers = Numbering.assign(ranked.stream().map(id -> seen.get(id).chunk.context()).toList(), o.topK());
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < ranked.size(); i++) candidates.add(candidate(seen.get(ranked.get(i)), numbers.get(i)));
        for (String id : dropped) candidates.add(candidate(seen.get(id), 0));
        for (String id : rest) candidates.add(candidate(seen.get(id), 0));
        int used = numbers.stream().mapToInt(Integer::intValue).max().orElse(0);
        steps.add(new Step("select", used == 0 ? "Nothing usable was found: the answer step will not call the model." : used + " passage(s) go into the prompt."));
        return new Retrieval(o.tenant(), o.question(), searched, o.mode().wire(), queries, candidates, used, steps, calls, in, out, embeddingCalls);
    }

    private static Candidate candidate(Track t, int number) {
        StoredChunk c = t.chunk;
        return new Candidate(number, c.source(), c.index(), c.section(), c.text(), c.context(), t.vectorRank, t.vectorScore, t.keywordRank, t.keywordScore,
                t.fusedRank, t.fusedScore, t.rerankScore);
    }
}
