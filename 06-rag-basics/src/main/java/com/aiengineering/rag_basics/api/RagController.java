package com.aiengineering.rag_basics.api;

import com.aiengineering.rag_basics.application.RagService;
import com.aiengineering.rag_basics.domain.model.Answer;
import com.aiengineering.rag_basics.domain.model.Comparison;
import com.aiengineering.rag_basics.domain.model.FrameworkAnswer;
import com.aiengineering.rag_basics.domain.model.Retrieval;
import com.aiengineering.rag_basics.domain.model.Settings;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The question side over HTTP. {@code /search} costs one embedding call; {@code /ask} and {@code /ask/springai} add one chat call;
 * {@code /compare} adds two.
 */
@RestController
public class RagController {
    public record Question(String question, Integer topK, Double threshold, String style) {}

    private final RagService rag;

    public RagController(RagService rag) {
        this.rag = rag;
    }

    @PostMapping("/search")
    public Retrieval search(@RequestBody Question q) {
        return rag.search(q.question(), q.topK(), q.threshold());
    }

    @PostMapping("/ask")
    public Answer ask(@RequestBody Question q) {
        return rag.ask(q.question(), q.topK(), q.threshold(), q.style());
    }

    @PostMapping("/compare")
    public Comparison compare(@RequestBody Question q) {
        return rag.compare(q.question(), q.topK(), q.threshold());
    }

    @PostMapping("/ask/springai")
    public FrameworkAnswer askWithSpringAi(@RequestBody Question q) {
        return rag.askWithFramework(q.question(), q.topK(), q.threshold());
    }

    @GetMapping("/settings")
    public Settings settings() {
        return rag.settings();
    }
}
