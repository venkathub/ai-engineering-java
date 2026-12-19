package com.aiengineering.prompt_engineering.domain.model;

/**
 * @param label        BILLING, TECHNICAL, OTHER, or UNPARSEABLE when the model did not follow the format
 * @param raw          exactly what the model said (so you can see format failures)
 * @param examplesUsed 0 = zero-shot; more = few-shot
 */
public record ClassifyResult(String label, String raw, int examplesUsed, Usage usage) {}
