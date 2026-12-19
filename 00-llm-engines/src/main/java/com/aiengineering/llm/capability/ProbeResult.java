package com.aiengineering.llm.capability;

/** Did the provider accept this sampling parameter at this value? */
public record ProbeResult(String param, String value, boolean accepted, String message) {}
