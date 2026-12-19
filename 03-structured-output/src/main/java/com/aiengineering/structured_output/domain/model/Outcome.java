package com.aiengineering.structured_output.domain.model;

import java.util.List;

/**
 * The final answer of an extraction use case.
 * {@code valid} is true only when the LAST attempt has no violations. {@code attempts} shows every try, so you can see the retry work.
 * {@code mode} is how the shape was enforced: "prompt" (schema in the prompt) or "native" (the provider constrained the reply).
 */
public record Outcome<T>(T value, List<String> violations, boolean valid, List<Attempt<T>> attempts, Usage usage, String mode) {
    /** The same outcome, labelled with the mode that produced it. */
    public Outcome<T> inMode(StructuredMode mode) {
        return new Outcome<>(value, violations, valid, attempts, usage, mode.label());
    }
}
