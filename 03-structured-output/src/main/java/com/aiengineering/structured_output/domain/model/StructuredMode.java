package com.aiengineering.structured_output.domain.model;

import java.util.Locale;

/**
 * HOW the reply is made to follow a type.
 * <ul>
 *   <li>{@link #PROMPT}: the schema is written into the prompt and the model is ASKED to obey it. Works on any model; a reply can still be
 *       fenced, chatty, cut off or the wrong type, so the parser and the retry loop earn their keep.</li>
 *   <li>{@link #NATIVE}: the schema goes to the provider as a request field ({@code output_config.format} on Anthropic) and the provider
 *       CONSTRAINS decoding to it. The reply is valid JSON of that shape, except when the model refuses or hits the token limit.</li>
 * </ul>
 * Either way the SHAPE is all that is covered: whether the values are TRUE is still the business rules' job.
 */
public enum StructuredMode {
    PROMPT, NATIVE;

    /** Missing or blank means {@link #PROMPT} (the default). Anything else must be one of the two names, so a typo is a 400, not a silent default. */
    public static StructuredMode parse(String raw) {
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
