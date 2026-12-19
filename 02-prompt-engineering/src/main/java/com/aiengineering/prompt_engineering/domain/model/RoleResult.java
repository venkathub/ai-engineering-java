package com.aiengineering.prompt_engineering.domain.model;

/** The same task answered under one role. */
public record RoleResult(String role, String answer, Usage usage) {}
