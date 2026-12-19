package com.aiengineering.llm_fundamentals.domain.rule;

import java.util.regex.Pattern;

/**
 * Validation of untrusted request values (cost and abuse control). Throws {@link IllegalArgumentException} with a
 * learner-friendly message; the API layer turns that into HTTP 400.
 */
public final class Inputs {
    public static final int QUESTION_LAB = 2_000, QUESTION_CHAT = 20_000, COUNT_TEXT = 200_000;
    private static final Pattern MODEL_ID = Pattern.compile("[A-Za-z0-9._-]{1,80}");
    private static final Pattern PROVIDER_MODEL_ID = Pattern.compile("[A-Za-z0-9._:/-]{1,120}");   // gateways use ids like deepseek/deepseek-v4.1-flash

    private Inputs() {}

    public static String question(String q, int max) {
        if (q == null || q.isBlank() || q.length() > max) throw new IllegalArgumentException("Question must be 1 to " + max + " characters.");
        return q;
    }

    public static Double temperature(Double t, double max) {
        if (t != null && (t < 0 || t > max)) throw new IllegalArgumentException("temperature must be 0 to " + (max == Math.rint(max) ? String.valueOf((long) max) : String.valueOf(max)) + ".");
        return t;
    }

    public static Double topP(Double p) {
        if (p != null && (p <= 0 || p > 1)) throw new IllegalArgumentException("topP must be above 0 and at most 1.");
        return p;
    }

    /** Returns null for "not given" (callers then use the configured model). The provider still decides whether the id exists. */
    public static String modelId(String id) {
        if (id == null || id.isBlank()) return null;
        String m = id.trim();
        if (!MODEL_ID.matcher(m).matches()) throw new IllegalArgumentException("Model id may only contain letters, digits, '.', '-' and '_'.");
        return m;
    }

    /** A model id as a provider names it (gateway ids may contain '/' and ':'). Unlike {@link #modelId} a missing id is an error. */
    public static String providerModelId(String id) {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Give a model id.");
        String m = id.trim();
        if (!PROVIDER_MODEL_ID.matcher(m).matches() || m.contains("..")) throw new IllegalArgumentException("Model id may only contain letters, digits, '.', '-', '_', '/' and ':'.");
        return m;
    }
}
