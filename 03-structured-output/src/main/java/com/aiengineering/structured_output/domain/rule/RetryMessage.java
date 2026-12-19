package com.aiengineering.structured_output.domain.rule;

import java.util.List;

/**
 * The follow-up message of the validate-then-retry loop: the original text plus exactly what was wrong.
 * WHY feed the problems back: "try again" repeats the mistake; naming the failed rules steers the second attempt.
 */
public final class RetryMessage {
    private RetryMessage() {}

    public static String build(String original, List<String> violations) {
        return original + "\n\nYour previous answer was rejected for these reasons:\n- " + String.join("\n- ", violations)
                + "\nAnswer again with corrected values. If a value is truly not in the text, use null; never invent one.";
    }
}
