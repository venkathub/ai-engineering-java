package com.aiengineering.llm_fundamentals.domain.model;

/** The active chat provider and model, the configured output cap, and the provider-reported limits. */
public record ModelOverview(String provider, String model, int configuredMaxTokens, String displayName,
                            Long maxInputTokens, Long maxOutputTokens, String error) {}
