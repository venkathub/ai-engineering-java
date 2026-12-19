package com.aiengineering.prompt_engineering.domain.port;

import java.util.List;

/** Port: where prompt templates live (here: files on the classpath; in an enterprise: a config service or a database). */
public interface TemplateStore {
    /** The raw text of a template, e.g. {@code "summarize-v1"}. Unknown name: {@link IllegalArgumentException}. */
    String load(String name);

    /** The versions that exist for a family, e.g. {@code "summarize"} gives {@code ["v1", "v2"]}, sorted. */
    List<String> versions(String family);
}
