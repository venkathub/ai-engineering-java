package com.aiengineering.rag_advanced.api;

import com.aiengineering.rag_advanced.application.RagService;
import com.aiengineering.rag_advanced.application.ScoreboardService;
import com.aiengineering.rag_advanced.domain.model.Answer;
import com.aiengineering.rag_advanced.domain.model.Comparison;
import com.aiengineering.rag_advanced.domain.model.Expanded;
import com.aiengineering.rag_advanced.domain.model.FrameworkAnswer;
import com.aiengineering.rag_advanced.domain.model.Retrieval;
import com.aiengineering.rag_advanced.domain.model.Rewritten;
import com.aiengineering.rag_advanced.domain.model.Scoreboard;
import com.aiengineering.rag_advanced.domain.model.Settings;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The question side over HTTP. One request shape for searching and asking: the question, whose documents, and one switch per technique.
 * With every switch off it is module 06: one embedding call to search, one chat call to answer.
 */
@RestController
public class RagController {
    /**
     * @param mode    vector (default), keyword or hybrid
     * @param rewrite make a follow-up standalone, using {@code history}
     * @param expand  how many other wordings to search as well (0 to 3)
     * @param rerank  let the model score and reorder the candidates
     * @param source  search one document only
     */
    public record Query(String tenant, String question, List<String> history, String source, String mode, Boolean rewrite, Integer expand, Boolean rerank,
                        Integer topK, Double threshold) {}
    public record RewriteRequest(String question, List<String> history) {}
    public record ExpandRequest(String question, Integer count) {}
    public record ScoreboardRequest(Boolean withModel) {}

    private final RagService rag;
    private final ScoreboardService scoreboard;

    public RagController(RagService rag, ScoreboardService scoreboard) {
        this.rag = rag;
        this.scoreboard = scoreboard;
    }

    @PostMapping("/search")
    public Retrieval search(@RequestBody Query q) {
        return rag.search(rag.options(q.tenant(), q.source(), q.question(), q.history(), q.mode(), q.rewrite(), q.expand(), q.rerank(), q.topK(), q.threshold()));
    }

    @PostMapping("/ask")
    public Answer ask(@RequestBody Query q) {
        return rag.ask(rag.options(q.tenant(), q.source(), q.question(), q.history(), q.mode(), q.rewrite(), q.expand(), q.rerank(), q.topK(), q.threshold()));
    }

    @PostMapping("/compare")
    public Comparison compare(@RequestBody Query q) {
        return rag.compare(rag.options(q.tenant(), q.source(), q.question(), q.history(), q.mode(), q.rewrite(), q.expand(), q.rerank(), q.topK(), q.threshold()));
    }

    @PostMapping("/ask/springai")
    public FrameworkAnswer askWithSpringAi(@RequestBody Query q) {
        return rag.askWithFramework(q.tenant(), q.question(), q.history(), q.rewrite(), q.expand(), q.topK(), q.threshold());
    }

    @PostMapping("/rewrite")
    public Rewritten rewrite(@RequestBody RewriteRequest r) {
        return rag.rewrite(r.question(), r.history());
    }

    @PostMapping("/expand")
    public Expanded expand(@RequestBody ExpandRequest r) {
        return rag.expand(r.question(), r.count());
    }

    @PostMapping("/scoreboard")
    public Scoreboard scoreboard(@RequestBody(required = false) ScoreboardRequest r) {
        return scoreboard.run(r != null && Boolean.TRUE.equals(r.withModel()));
    }

    @GetMapping("/settings")
    public Settings settings() {
        return rag.settings();
    }
}
