package com.aiengineering.structured_output.domain.model;

/** One follow-up found in meeting notes. {@code owner} and {@code due} are null when the notes do not say. */
public record ActionItem(String owner, String task, String due) {}
