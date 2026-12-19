package com.aiengineering.structured_output.domain.model;

/** A JSON schema Spring AI would append to the prompt, with a rough token estimate (characters / 4). */
public record SchemaInfo(String name, String description, String jsonSchema, int approxTokens) {}
