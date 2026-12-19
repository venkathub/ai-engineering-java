package com.aiengineering.structured_output.domain.rule;

/** Models often wrap JSON in a markdown fence. Strip it deliberately instead of hoping the parser copes. */
public final class Json {
    private Json() {}

    public static boolean hasFence(String raw) {
        return raw != null && raw.strip().startsWith("```");
    }

    /** Removes a leading ```json (or ```) line and a trailing ``` line. Returns the input unchanged when there is no fence. */
    public static String stripFences(String raw) {
        if (!hasFence(raw)) return raw == null ? "" : raw.strip();
        String s = raw.strip();
        int firstNewline = s.indexOf('\n');
        s = firstNewline < 0 ? "" : s.substring(firstNewline + 1);
        s = s.strip();
        if (s.endsWith("```")) s = s.substring(0, s.length() - 3).strip();
        return s;
    }
}
