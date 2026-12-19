package com.aiengineering.structured_output.domain.model;

import java.util.List;

/**
 * The final answer of an extraction use case.
 * {@code valid} is true only when the LAST attempt has no violations. {@code attempts} shows every try, so you can see the retry work.
 */
public record Outcome<T>(T value, List<String> violations, boolean valid, List<Attempt<T>> attempts, Usage usage) {}
