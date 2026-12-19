package com.aiengineering.plainllm.model;

import com.aiengineering.plainllm.LlmHttpException;

import java.util.Locale;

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

    public static boolean looksRetired(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            String m = t.getMessage() == null ? "" : t.getMessage().toLowerCase(Locale.ROOT);
            if (m.contains("429") || m.contains("rate limit") || m.contains("rate_limit") || m.contains("usage limit") || m.contains("insufficient")
                    || m.contains("401") || m.contains("unauthorized") || m.contains("api key")
                    || m.contains("500") || m.contains("502") || m.contains("503") || m.contains("504") || m.contains("overloaded") || m.contains("timed out")) return false;
            if (t instanceof LlmHttpException h && h.status() == 404 && m.contains("model")) return true;
            if (!m.contains("model")) continue;
            if (m.contains("404") || m.contains("model_not_found") || m.contains("not_found") || m.contains("not found") || m.contains("does not exist")
                    || m.contains("decommission") || m.contains("deprecat") || m.contains("retired") || m.contains("no longer")
                    || m.contains("unknown model") || m.contains("invalid model") || m.contains("not a valid model") || m.contains("no such model")
                    || m.contains("model is unavailable") || m.contains("model is not available")) return true;   // wordings seen from real gateways (OpenCode, AICredits)
        }
        return false;
    }
}
