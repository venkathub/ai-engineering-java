package com.aiengineering.llm_fundamentals.domain.model;

/** Did the provider accept this sampling parameter at this value? */
public record ProbeResult(String param, String value, boolean accepted, String message) {}
