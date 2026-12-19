package com.aiengineering.plainllm.model;

import com.aiengineering.plainllm.LlmHttpException;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Decides whether a failed call means "this model no longer exists" (retired, renamed, removed) as opposed to any other failure.
 * <ul>
 *   <li><b>Why careful</b>: swapping a model on the wrong error would hide real problems (a bad key, a rate limit, a rejected parameter),
 *       so it must be a clear "unknown model" signal and nothing else.</li>
 *   <li><b>How</b>: reads the message of the error and its causes (the three engines wrap errors differently). It needs the word "model" plus a
 *       not-found signal: HTTP 404, {@code model_not_found}, "does not exist", "not a valid model", "model is unavailable", "decommissioned",
 *       "deprecated", "retired", "no longer available" (the last wordings were seen from OpenCode and AICredits).
 *       Rate limits (429), plan limits (403 "free usage") and parameter errors never count.</li>
 * </ul>
 */
public final class ModelGone {
    private ModelGone() {}

    /** HTTP status codes count only as whole numbers: a model id such as claude-3-7-sonnet-2025<b>0219</b> or a request id must not read as 502. */
    private static final Pattern NOT_A_MODEL_PROBLEM = Pattern.compile("(?<![0-9a-z])(429|401|500|502|503|504)(?![0-9a-z])");
    private static final Pattern NOT_FOUND_STATUS = Pattern.compile("(?<![0-9a-z])404(?![0-9a-z])");

    public static boolean looksRetired(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            String m = t.getMessage() == null ? "" : t.getMessage().toLowerCase(Locale.ROOT);
            if (NOT_A_MODEL_PROBLEM.matcher(m).find() || m.contains("rate limit") || m.contains("rate_limit") || m.contains("usage limit") || m.contains("insufficient")
                    || m.contains("unauthorized") || m.contains("api key") || m.contains("overloaded") || m.contains("timed out")) return false;
            if (t instanceof LlmHttpException h && h.status() == 404 && m.contains("model")) return true;
            if (!m.contains("model")) continue;
            if (NOT_FOUND_STATUS.matcher(m).find() || m.contains("model_not_found") || m.contains("not_found") || m.contains("not found") || m.contains("does not exist")
                    || m.contains("decommission") || m.contains("deprecat") || m.contains("retired") || m.contains("no longer")
                    || m.contains("unknown model") || m.contains("invalid model") || m.contains("not a valid model") || m.contains("no such model")
                    || m.contains("model is unavailable") || m.contains("model is not available")) return true;   // wordings seen from real gateways (OpenCode, AICredits)
        }
        return false;
    }
}
