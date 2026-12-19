package com.aiengineering.prompt_engineering.domain.rule;

import java.util.Locale;
import java.util.Set;

/**
 * Reads a classifier's reply. WHY: the prompt says "reply with the label only", but models sometimes add words.
 * Instead of trusting the format, we check it and say UNPARSEABLE when it is wrong, so a format failure is visible.
 */
public final class Labels {
    public static final Set<String> TICKET = Set.of("BILLING", "TECHNICAL", "OTHER");
    public static final String UNPARSEABLE = "UNPARSEABLE";

    private Labels() {}

    public static String parse(String raw, Set<String> allowed) {
        if (raw == null) return UNPARSEABLE;
        String cleaned = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z_ ]", " ").trim();
        if (allowed.contains(cleaned)) return cleaned;
        // tolerate "BILLING because ..." but not a reply that mentions several labels
        var found = allowed.stream().filter(l -> java.util.Arrays.asList(cleaned.split("\\s+")).contains(l)).toList();
        return found.size() == 1 && cleaned.startsWith(found.get(0)) ? found.get(0) : UNPARSEABLE;
    }
}
