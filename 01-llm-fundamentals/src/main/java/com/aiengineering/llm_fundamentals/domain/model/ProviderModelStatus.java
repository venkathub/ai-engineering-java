package com.aiengineering.llm_fundamentals.domain.model;

/** Which model a provider uses now versus what is configured; {@code notice} explains a replaced (retired) model, {@code suggestion} a proposed one that was not applied. */
public record ProviderModelStatus(String provider, String id, String model, String configuredModel, boolean replaced, String notice, String suggestion) {}
