package com.aiengineering.llm_fundamentals.domain.model;

/** Limits the provider reports for a model. {@code error} is set (and the rest null) when the lookup failed. */
public record ModelInfo(String displayName, Long maxInputTokens, Long maxOutputTokens, String error) {}
