package com.aiengineering.evaluation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

/**
 * Uses a second LLM call to grade an answer ("LLM-as-judge").
 *
 * <ul>
 *   <li><b>What</b>: asks a judge model "is this answer faithful to the context? score 1-5 and explain".</li>
 *   <li><b>Why</b>: free-text answers can't be compared with equals(); humans don't scale.</li>
 *   <li><b>When</b>: for relevance and faithfulness (hallucination) checks.</li>
 *   <li><b>Where</b>: test/CI and sampled production monitoring.</li>
 *   <li><b>Who</b>: calibrate the judge against human labels before trusting it.</li>
 *   <li><b>Which</b>: judges are biased and noisy - use a rubric, ideally a different/stronger model. TODO(learner): run the judge 3x and take the median.</li>
 *   <li><b>How</b>: structured output (module 03) into {@code Verdict(int score, String reason)}.</li>
 * </ul>
 */
@Component
public class LlmJudgeEvaluator {
    private static final Logger log = LoggerFactory.getLogger(LlmJudgeEvaluator.class);


    public record Verdict(int score, String reason) {}

    private final ChatClient chatClient;

    public LlmJudgeEvaluator(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    public Verdict judge(String question, String answer, String context) {
        log.debug("LLM-as-judge: second model call grading faithfulness and relevance");
        return chatClient.prompt().user("""
                You are a strict evaluator. Rate the ANSWER from 1 to 5 for faithfulness to the CONTEXT
                (5 = every claim supported by the context, 1 = contradicts or invents facts) and relevance to the QUESTION.
                Give the lower of the two. Return JSON {"score": <1-5>, "reason": "<one sentence>"}.
                QUESTION: %s
                CONTEXT: %s
                ANSWER: %s
                """.formatted(question, context, answer)).call().entity(Verdict.class);
    }
}
