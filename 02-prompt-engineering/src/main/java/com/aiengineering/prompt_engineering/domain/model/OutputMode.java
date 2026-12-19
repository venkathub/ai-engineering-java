package com.aiengineering.prompt_engineering.domain.model;

import java.util.Locale;

/**
 * HOW a technique's reply is shaped.
 * <ul>
 *   <li>{@link #PROMPT}: the format is asked for in the prompt ("reply with the label only", "end with ANSWER:") and the reply text is CHECKED afterwards.</li>
 *   <li>{@link #NATIVE}: the format is sent to the provider as a JSON schema (provider-native structured output); the provider constrains the reply to it.</li>
 * </ul>
 * Native shapes the reply; it does not make the model reason better or classify more accurately.
 */
public enum OutputMode {
    PROMPT, NATIVE;

    /** Missing or blank is {@link #PROMPT}; anything else must be one of the two names (a typo is a 400, not a silent default). */
    public static OutputMode parse(String raw) {
        if (raw == null || raw.isBlank()) return PROMPT;
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "prompt" -> PROMPT;
            case "native" -> NATIVE;
            default -> throw new IllegalArgumentException("mode must be 'prompt' or 'native'");
        };
    }

    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }
}
