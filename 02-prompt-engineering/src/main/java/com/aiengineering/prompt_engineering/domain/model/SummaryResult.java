package com.aiengineering.prompt_engineering.domain.model;

/** The rendered prompt that was sent, the model's answer, and what it cost. */
public record SummaryResult(RenderedPrompt prompt, String answer, Usage usage) {}
