package com.aiengineering.prompt_engineering;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Prompt versioning.
 *
 * <ul>
 *   <li><b>What</b>: maps a prompt name to the ACTIVE version, e.g. summarize -> summarize-v1.</li>
 *   <li><b>Why</b>: prompts change behaviour like code; you need rollback and measurable comparison.</li>
 *   <li><b>When</b>: from the first production release onward.</li>
 *   <li><b>Where</b>: here a property ({@code app.prompts.summarize-version}); in enterprises a config service.</li>
 *   <li><b>Who</b>: owned jointly by AI engineers and product; approved via PR review.</li>
 *   <li><b>Which</b>: log the version with each answer so quality regressions can be traced (module 14).</li>
 *   <li><b>How</b>: naming convention + lookup. TODO(learner): route X% of traffic to a new version (A/B).</li>
 * </ul>
 */
@Component
public class PromptRegistry {
    private static final Logger log = LoggerFactory.getLogger(PromptRegistry.class);


    private final String summarizeVersion;

    public PromptRegistry(@Value("${app.prompts.summarize-version:v1}") String summarizeVersion) {
        this.summarizeVersion = summarizeVersion;
    }

    public String resolve(String promptName) {
        return switch (promptName) {
            case "summarize" -> { log.debug("prompt registry: active version of summarize is {}", summarizeVersion); yield "summarize-" + summarizeVersion; }
            default -> throw new IllegalArgumentException("Unknown prompt: " + promptName);
        };
    }
}
