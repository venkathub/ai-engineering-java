package com.aiengineering.prompt_engineering.domain.model;

/**
 * A template after its variables were filled in.
 *
 * @param template the template family, e.g. "summarize"
 * @param version  the version that was used, e.g. "v1"
 * @param source   WHY this version: "requested" (caller asked), "ab-test" (traffic split) or "active" (the configured default)
 * @param text     the final prompt text that is sent to the model
 */
public record RenderedPrompt(String template, String version, String source, String text) {}
