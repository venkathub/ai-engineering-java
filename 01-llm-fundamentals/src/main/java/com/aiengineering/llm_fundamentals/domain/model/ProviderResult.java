package com.aiengineering.llm_fundamentals.domain.model;

/**
 * One provider's answer (or its failure) in the side-by-side comparison. A failing provider never fails the others.
 * @param note set when the configured model was retired and another model of the same provider answered; says which and why
 */
public record ProviderResult(String provider, String model, boolean ok, String answer,
                             Long inputTokens, Long outputTokens, long ms, String error, String note) {
    public ProviderResult(String provider, String model, boolean ok, String answer, Long inputTokens, Long outputTokens, long ms, String error) {
        this(provider, model, ok, answer, inputTokens, outputTokens, ms, error, null);
    }
}
