package com.aiengineering.prompt_engineering.domain.rule;

/**
 * Splits a chain-of-thought reply into the steps and the final answer.
 * The prompt asks the model to finish with a line {@code ANSWER: ...}; that marker is the contract.
 * If the model forgot it, the whole text is the reasoning and the last non-empty line is taken as the answer.
 */
public final class Reasoning {
    private static final String MARKER = "ANSWER:";

    private Reasoning() {}

    /** @return {reasoning, answer} */
    public static String[] split(String reply) {
        String text = reply == null ? "" : reply.strip();
        int at = text.toUpperCase(java.util.Locale.ROOT).lastIndexOf(MARKER);
        if (at >= 0) return new String[]{text.substring(0, at).strip(), text.substring(at + MARKER.length()).strip()};
        String[] lines = text.split("\\R");
        String last = lines.length == 0 ? "" : lines[lines.length - 1].strip();
        return new String[]{text, last};
    }
}
