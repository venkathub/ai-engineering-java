package com.aiengineering.prompt_engineering.domain.model;

/**
 * @param mode      "direct" (answer only) or "step-by-step" (chain-of-thought)
 * @param reasoning the steps the model wrote (empty in direct mode)
 * @param answer    the final answer
 */
public record ReasoningResult(String mode, String reasoning, String answer, Usage usage) {}
