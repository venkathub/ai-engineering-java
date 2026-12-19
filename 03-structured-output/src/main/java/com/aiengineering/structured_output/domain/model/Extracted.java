package com.aiengineering.structured_output.domain.model;

/** What the model port returns: the parsed value and the tokens that call used. */
public record Extracted<T>(T value, Usage usage) {}
