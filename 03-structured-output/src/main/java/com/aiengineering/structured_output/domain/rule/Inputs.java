package com.aiengineering.structured_output.domain.rule;

/** Input limits, checked before any model call. Pure Java. */
public final class Inputs {
    public static final int TEXT_MAX = 20_000;

    private Inputs() {}

    public static String text(String value) {
        if (value == null || value.isBlank() || value.length() > TEXT_MAX) {
            throw new IllegalArgumentException("Text must be 1 to " + TEXT_MAX + " characters.");
        }
        return value;
    }
}
