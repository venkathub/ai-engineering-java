package com.aiengineering.prompt_engineering.domain.rule;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Input limits, in one place. WHY: everything a caller sends ends up INSIDE a prompt (and is billed), so it is checked here.
 * Every failure is an {@link IllegalArgumentException}, which the API turns into HTTP 400.
 */
public final class Inputs {
    public static final int TEXT_MAX = 20_000, QUESTION_MAX = 2_000, DEFAULT_MAX_WORDS = 60, MAX_ROLES = 4;
    public static final String DEFAULT_ROLE = "technical writer";
    // Roles are pasted into "You are a {role}." so only plain words are allowed: no braces, tags, quotes or line breaks.
    private static final Pattern ROLE = Pattern.compile("[\\p{L}\\p{N} ,'-]{1,60}");
    private static final Pattern VERSION = Pattern.compile("v[0-9]{1,3}");
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._@-]{1,80}");

    private Inputs() {}

    public static String text(String t, int max) {
        if (t == null || t.isBlank() || t.length() > max) throw new IllegalArgumentException("Text must be 1 to " + max + " characters.");
        return t;
    }

    public static String role(String r) {
        if (r == null || r.isBlank()) return DEFAULT_ROLE;
        String role = r.trim();
        if (!ROLE.matcher(role).matches()) throw new IllegalArgumentException("A role is 1 to 60 plain characters: letters, digits, spaces, comma, apostrophe, hyphen.");
        return role;
    }

    public static int maxWords(Integer w) {
        if (w == null) return DEFAULT_MAX_WORDS;
        if (w < 5 || w > 300) throw new IllegalArgumentException("maxWords must be 5 to 300.");
        return w;
    }

    /** A requested version such as "v2", or null when the caller did not ask for one. */
    public static String version(String v) {
        if (v == null || v.isBlank()) return null;
        String version = v.trim();
        if (!VERSION.matcher(version).matches()) throw new IllegalArgumentException("A version looks like v1, v2, v10.");
        return version;
    }

    /** A stable caller key for A/B routing, or null. */
    public static String userKey(String k) {
        if (k == null || k.isBlank()) return null;
        String key = k.trim();
        if (!KEY.matcher(key).matches()) throw new IllegalArgumentException("userKey is 1 to 80 characters: letters, digits, '.', '_', '@', '-'.");
        return key;
    }

    public static List<String> roles(List<String> roles) {
        if (roles == null || roles.isEmpty()) throw new IllegalArgumentException("Give 1 to " + MAX_ROLES + " roles.");
        List<String> out = new ArrayList<>();
        for (String r : roles) {
            String role = role(r);
            if (!out.contains(role)) out.add(role);
        }
        if (out.size() > MAX_ROLES) throw new IllegalArgumentException("Give 1 to " + MAX_ROLES + " roles.");
        return out;
    }
}
