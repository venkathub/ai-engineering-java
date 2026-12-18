package com.aiengineering.evaluation;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** POST /eval/run (golden set), POST /eval/judge (LLM-as-judge), POST /eval/retrieval (hit-rate + MRR, free). */
@RestController
public class EvaluationController {

    public record RunRequest(List<GoldenSetRunner.EvalCase> cases) {}
    public record JudgeRequest(String question, String answer, String context) {}
    public record RetrievalRequest(List<List<String>> retrieved, List<String> expected, Integer k) {}

    private final GoldenSetRunner runner;
    private final LlmJudgeEvaluator judge;

    public EvaluationController(GoldenSetRunner runner, LlmJudgeEvaluator judge) {
        this.runner = runner;
        this.judge = judge;
    }

    @PostMapping("/eval/run")
    public Map<String, Object> run(@RequestBody RunRequest r) {
        if (r.cases() == null || r.cases().isEmpty() || r.cases().size() > 10) throw new IllegalArgumentException("1-10 cases");
        var results = runner.run(r.cases());
        double avg = results.stream().mapToDouble(GoldenSetRunner.EvalResult::score).average().orElse(0);
        return Map.of("passRate", results.stream().filter(GoldenSetRunner.EvalResult::passed).count() + "/" + results.size(),
                "averageScore", avg, "results", results);
    }

    @PostMapping("/eval/judge")
    public LlmJudgeEvaluator.Verdict judge(@RequestBody JudgeRequest r) { return judge.judge(r.question(), r.answer(), r.context()); }

    @PostMapping("/eval/retrieval")
    public Map<String, Double> retrieval(@RequestBody RetrievalRequest r) {
        int k = r.k() == null ? 3 : r.k();
        return Map.of("hitRateAtK", RetrievalMetrics.hitRateAtK(r.retrieved(), r.expected(), k),
                "mrr", RetrievalMetrics.mrr(r.retrieved(), r.expected()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public String bad(IllegalArgumentException e) { return e.getMessage(); }
}
