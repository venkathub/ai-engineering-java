package com.aiengineering.prompt_engineering.domain.model;

import java.util.List;

/** The shapes the provider is asked to return in native mode (see {@code NativeSchemas}). */
public final class NativeAnswers {
    private NativeAnswers() {}

    /** A classification: the label is one of the allowed values. */
    public record Label(String label) {}

    /** A chain-of-thought answer with the steps and the final answer as separate fields. {@code steps} is empty in direct mode. */
    public record Reasoning(List<String> steps, String answer) {}
}
