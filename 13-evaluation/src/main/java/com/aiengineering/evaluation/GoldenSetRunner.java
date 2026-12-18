package com.aiengineering.evaluation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

/**
 * Runs a curated question set against the AI feature and records scores.
 *
 * <ul>
 *   <li><b>What</b>: calls the system under test for each golden case, scores keyword coverage.</li>
 *   <li><b>Why</b>: gives a repeatable number you can track over time (regression gate).</li>
 *   <li><b>When</b>: in CI and before releases.</li>
 *   <li><b>Where</b>: cases arrive in the request here; in a real repo they live in src/test/resources/golden/*.json.</li>
 *   <li><b>Who</b>: domain experts own the expected facts.</li>
 *   <li><b>Which</b>: keep it small enough to run cheaply (30-100 cases), grow from real failures. Keyword matching is crude: pair with {@link LlmJudgeEvaluator}.</li>
 *   <li><b>How</b>: answer -> check each mustMention term -> score = fraction found; pass when score == 1.0.</li>
 * </ul>
 */
@Service
public class GoldenSetRunner {
    private static final Logger log = LoggerFactory.getLogger(GoldenSetRunner.class);


    public record EvalCase(String question, List<String> mustMention) {}
    public record EvalResult(String question, String answer, boolean passed, double score, List<String> missing) {}

    private final ChatClient chatClient;

    public GoldenSetRunner(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    public List<EvalResult> run(List<EvalCase> cases) {
        log.debug("golden set: running {} case(s), one LLM call each", cases.size());
        return cases.stream().map(c -> {
            String answer = chatClient.prompt().user(c.question()).call().content();
            String lower = answer.toLowerCase(Locale.ROOT);
            List<String> missing = c.mustMention().stream().filter(t -> !lower.contains(t.toLowerCase(Locale.ROOT))).toList();
            double score = c.mustMention().isEmpty() ? 1.0 : 1.0 - (double) missing.size() / c.mustMention().size();
            log.debug("case \"{}\": missing facts={} -> score={}", c.question(), missing, score);
            return new EvalResult(c.question(), answer, missing.isEmpty(), score, missing);
        }).toList();
    }
}
