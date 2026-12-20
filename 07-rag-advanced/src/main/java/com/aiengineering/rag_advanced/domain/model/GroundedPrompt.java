package com.aiengineering.rag_advanced.domain.model;

/** Exactly what is sent to the model: the system text and the one user message. {@code system} is null when none is sent. */
public record GroundedPrompt(String system, String user) {}
