package com.aiengineering.labguards;

import com.aiengineering.providers.ProviderCatalog;

import java.util.regex.Pattern;

/**
 * Cleans provider error text before it is sent to the browser or written to a log.
 *
 * <ul>
 *   <li><b>What</b>: removes anything that looks like an API key and caps the length.</li>
 *   <li><b>Why</b>: some providers echo a masked copy of the key in 401 errors; the lab page shows error text to the learner.</li>
 *   <li><b>Where</b>: used by the API layer (error responses), the application layer and the provider adapters, so it lives in the shared library {@code 00-lab-guards}.</li>
 *   <li><b>How</b>: a regex over {@code sk-...} style tokens. Defence in depth, not a substitute for never logging keys.</li>
 * </ul>
 */
public final class Redact {
    private static final Pattern KEY = ProviderCatalog.keyPattern(1, "A-Za-z0-9_*.\\-");   // every known provider key shape

    private Redact() {}

    public static String message(Throwable t) {
        String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        return text(m);
    }

    public static String text(String s) {
        if (s == null) return "";
        String cleaned = KEY.matcher(s).replaceAll("[key redacted]").replace('\n', ' ');
        return cleaned.length() > 300 ? cleaned.substring(0, 300) + "..." : cleaned;
    }
}
