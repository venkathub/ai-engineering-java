package com.aiengineering.prompt_engineering.domain.model;

/**
 * @param mode      "direct" (answer only) or "step-by-step" (chain-of-thought)
 * @param reasoning the steps the model wrote (empty in direct mode)
 * @param answer    the final answer
 * @param output    "prompt" (split out of the reply text at {@code ANSWER:}) or "native" (the provider returned {@code steps} and {@code answer} as JSON fields)
 */
public record ReasoningResult(String mode, String reasoning, String answer, Usage usage, String output) {
    /** Prompt mode (the default): the steps and the answer are split out of the reply text. */
    public ReasoningResult(String mode, String reasoning, String answer, Usage usage) {
        this(mode, reasoning, answer, usage, OutputMode.PROMPT.label());
    }
}
