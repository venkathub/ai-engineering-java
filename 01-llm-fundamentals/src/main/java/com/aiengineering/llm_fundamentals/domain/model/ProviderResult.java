package com.aiengineering.llm_fundamentals.domain.model;

/** One provider's answer (or its failure) in the side-by-side comparison. A failing provider never fails the others. */
public record ProviderResult(String provider, String model, boolean ok, String answer,
                             Long inputTokens, Long outputTokens, long ms, String error) {}
