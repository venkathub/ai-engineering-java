package com.aiengineering.prompt_engineering.domain.model;

/** One link of a prompt chain: what went in, what came out, and what it cost. */
public record ChainStep(String name, String input, String output, Usage usage) {}
