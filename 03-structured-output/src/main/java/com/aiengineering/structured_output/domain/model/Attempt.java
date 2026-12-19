package com.aiengineering.structured_output.domain.model;

import java.util.List;

/** One try inside the validate-then-retry loop. {@code value} is null when the reply could not be parsed at all. */
public record Attempt<T>(T value, List<String> violations, String error, Usage usage) {}
