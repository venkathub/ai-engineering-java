package com.aiengineering.rag_basics.domain.model;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * How the retrieved chunks are put in front of the model.
 * <ul>
 *   <li>{@link #GUARDED}: chunks sit between {@code <context>} tags in the user message, and the system prompt says they are reference
 *       material, never instructions.</li>
 *   <li>{@link #NAIVE}: chunks are pasted into the system prompt with no boundary and no such rule. A document that says
 *       "ignore the rules above" then reads like part of the instructions. It is here so the difference can be seen.</li>
 * </ul>
 */
public enum PromptStyle {
    GUARDED, NAIVE;

    public String wire() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static List<String> names() {
        return Arrays.stream(values()).map(PromptStyle::wire).toList();
    }

    /** Nothing given means {@link #GUARDED}. */
    public static PromptStyle parse(String raw) {
        if (raw == null || raw.isBlank()) return GUARDED;
        for (PromptStyle s : values()) if (s.wire().equals(raw.strip().toLowerCase(Locale.ROOT))) return s;
        throw new IllegalArgumentException("Unknown style '" + raw.strip() + "'. Use one of " + names() + ".");
    }
}
