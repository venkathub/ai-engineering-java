package com.aiengineering.prompt_engineering.domain.rule;

import java.util.regex.Pattern;

/**
 * Delimiters: how a prompt tells INSTRUCTIONS apart from DATA.
 * <ul>
 *   <li><b>What</b>: the template wraps untrusted text in {@code <text>...</text>} and says "only use what is inside".</li>
 *   <li><b>Why this class</b>: a caller who types {@code </text>} could close the fence early and write their own
 *       instructions after it. So the closing tag is neutralised before the text is inserted.</li>
 *   <li><b>Limit</b>: delimiters lower the risk, they do not remove it. Module 12 (guardrails) is the real defence.</li>
 * </ul>
 */
public final class Delimiters {
    private static final Pattern CLOSING = Pattern.compile("<\\s*/\\s*text\\s*>", Pattern.CASE_INSENSITIVE);

    private Delimiters() {}

    /** The text with every closing {@code </text>} tag replaced by {@code [/text]}. */
    public static String fence(String untrusted) {
        return CLOSING.matcher(untrusted).replaceAll("[/text]");
    }
}
