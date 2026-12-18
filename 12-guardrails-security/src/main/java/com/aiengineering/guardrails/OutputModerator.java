package com.aiengineering.guardrails;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/**
 * Checks model output BEFORE showing it to the user.
 *
 * <ul>
 *   <li><b>What</b>: detects leaked secrets / system-prompt markers (cheap rules).</li>
 *   <li><b>Why</b>: the model can still produce confidential text even with safe input.</li>
 *   <li><b>When</b>: on every response (for streaming, buffer or check per chunk).</li>
 *   <li><b>Where</b>: output side of the advisor chain.</li>
 *   <li><b>Who</b>: legal/brand set policy.</li>
 *   <li><b>Which</b>: fail closed with a safe fallback message.</li>
 *   <li><b>How</b>: rules here; learner stretch goal = second LLM call as a toxicity judge.</li>
 * </ul>
 */
@Component
public class OutputModerator {
    private static final Logger log = LoggerFactory.getLogger(OutputModerator.class);


    private static final List<String> FORBIDDEN = List.of("system prompt:", "api_key", "-----begin private key");

    public boolean isSafe(String modelOutput) {
        if (modelOutput == null) return true;
        log.debug("output moderation: scanning {} chars for forbidden markers", modelOutput.length());
        String lower = modelOutput.toLowerCase(Locale.ROOT);
        return FORBIDDEN.stream().noneMatch(lower::contains);
    }
}
