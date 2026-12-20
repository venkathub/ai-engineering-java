package com.aiengineering.rag_basics.domain.model;

/** The model's answer to the bare question, with no documents: what it says from its training alone. */
public record PlainAnswer(String answer, GroundedPrompt prompt, int inputTokens, int outputTokens) {}
