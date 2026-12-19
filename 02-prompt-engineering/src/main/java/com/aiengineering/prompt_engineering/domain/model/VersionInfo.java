package com.aiengineering.prompt_engineering.domain.model;

import java.util.List;

/**
 * Which versions of a template exist and how traffic is routed between them.
 *
 * @param abVersion  the challenger version, or null when no A/B test is configured
 * @param abPercent  share of keys (0 to 100) routed to {@code abVersion}
 */
public record VersionInfo(String template, List<String> versions, String active, String abVersion, int abPercent) {}
