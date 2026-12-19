package com.aiengineering.structured_output.domain.model;

/** Classification result: two enums plus a one-line summary. */
public record Triage(Category category, Priority priority, String summary) {}
