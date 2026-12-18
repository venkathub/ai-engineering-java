package com.aiengineering.llm_fundamentals.domain.model;

/** One generation with explicit sampling settings, as the provider reported it. */
public record Completion(String model, Double temperature, Double topP, String answer,
                         Long inputTokens, Long outputTokens, String stopReason, long ms) {}
