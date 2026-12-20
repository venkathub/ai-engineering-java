package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.Candidate;
import com.aiengineering.rag_advanced.domain.model.Probe;
import com.aiengineering.rag_advanced.domain.model.Retrieval;
import com.aiengineering.rag_advanced.domain.model.ScoreDetail;
import com.aiengineering.rag_advanced.domain.model.ScoreRow;
import com.aiengineering.rag_advanced.domain.model.Scoreboard;
import com.aiengineering.rag_advanced.domain.model.SearchMode;
import com.aiengineering.rag_advanced.domain.model.SearchOptions;
import com.aiengineering.rag_advanced.domain.port.ChunkStore;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Measures retrieval instead of guessing: the same ten questions under each technique, and where the right chunk landed.
 * <ul>
 *   <li><b>Why</b>: every technique of this module costs something. Whether it is worth it for your documents is a number, not an
 *       opinion: how often is the right chunk first, how often among the first three.</li>
 *   <li><b>What is measured</b>: retrieval only. No answer is written, so the three free techniques (vector, keyword, hybrid) cost
 *       embedding calls and nothing else. The two with a model in them are opt-in.</li>
 *   <li><b>What it is not</b>: ten questions written by the author of the documents. Real evaluation needs many questions from real
 *       users and also judges the answers (module 13).</li>
 * </ul>
 */
@Service
public class ScoreboardService {
    private final Retriever retriever;
    private final ChunkStore store;
    private final RagDefaults defaults;

    public ScoreboardService(Retriever retriever, ChunkStore store, RagDefaults defaults) {
        this.retriever = retriever;
        this.store = store;
        this.defaults = defaults;
    }

    /** One way of retrieving, by name. */
    private record Technique(String name, SearchMode mode, boolean rewrite, boolean rerank) {}

    public Scoreboard run(boolean withModel) {
        if (store.documents(SampleCorpus.NORTHWIND).isEmpty()) {
            throw new IllegalArgumentException("The scoreboard asks about the sample documents. Add them first (POST /documents/sample).");
        }
        List<Technique> techniques = new ArrayList<>(List.of(new Technique("vector", SearchMode.VECTOR, false, false),
                new Technique("keyword", SearchMode.KEYWORD, false, false), new Technique("hybrid", SearchMode.HYBRID, false, false)));
        if (withModel) {
            techniques.add(new Technique("hybrid + rewrite", SearchMode.HYBRID, true, false));
            techniques.add(new Technique("hybrid + rewrite + rerank", SearchMode.HYBRID, true, true));
        }
        List<Probe> probes = SampleCorpus.probes();
        Map<String, int[]> totals = new LinkedHashMap<>();        // hit@1, hit@3, chat calls
        Map<String, Double> reciprocal = new LinkedHashMap<>();
        List<ScoreDetail> details = new ArrayList<>();
        for (Probe probe : probes) {
            Map<String, Integer> ranks = new LinkedHashMap<>();
            for (Technique t : techniques) {
                Retrieval found = retriever.retrieve(new SearchOptions(probe.tenant(), null, probe.question(), probe.history(), t.mode(), t.rewrite(), 0, t.rerank(),
                        defaults.topK(), defaults.threshold()));
                int rank = rankOf(found.candidates(), probe.expect());
                ranks.put(t.name(), rank);
                int[] sum = totals.computeIfAbsent(t.name(), n -> new int[3]);
                if (rank == 1) sum[0]++;
                if (rank >= 1 && rank <= 3) sum[1]++;
                sum[2] += found.helperCalls();
                reciprocal.merge(t.name(), rank == 0 ? 0.0 : 1.0 / rank, Double::sum);
            }
            details.add(new ScoreDetail(probe.question(), probe.why(), probe.expect(), ranks));
        }
        List<ScoreRow> rows = new ArrayList<>();
        for (Technique t : techniques) {
            int[] sum = totals.get(t.name());
            rows.add(new ScoreRow(t.name(), probes.size(), sum[0], sum[1], Math.round(reciprocal.get(t.name()) / probes.size() * 1000) / 1000.0, sum[2]));
        }
        return new Scoreboard(rows, details);
    }

    /** The place of the first candidate whose context holds the expected text; 0 when none does. */
    static int rankOf(List<Candidate> candidates, String expect) {
        for (int i = 0; i < candidates.size(); i++) if (candidates.get(i).context().contains(expect)) return i + 1;
        return 0;
    }
}
