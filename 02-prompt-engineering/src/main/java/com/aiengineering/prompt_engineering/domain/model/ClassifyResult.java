package com.aiengineering.prompt_engineering.domain.model;

/**
 * @param label        BILLING, TECHNICAL, OTHER, or UNPARSEABLE when the model did not follow the format
 * @param raw          exactly what the model said (so you can see format failures)
 * @param examplesUsed 0 = zero-shot; more = few-shot
 * @param mode         "prompt" (the format was asked for in the prompt and checked) or "native" (the provider enforced a JSON schema)
 */
public record ClassifyResult(String label, String raw, int examplesUsed, Usage usage, String mode) {
    /** Prompt mode (the default). */
    public ClassifyResult(String label, String raw, int examplesUsed, Usage usage) {
        this(label, raw, examplesUsed, usage, OutputMode.PROMPT.label());
    }
}
