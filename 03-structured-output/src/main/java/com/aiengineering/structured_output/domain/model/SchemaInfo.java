package com.aiengineering.structured_output.domain.model;

/**
 * The two forms of one type's JSON schema. {@code jsonSchema} is what prompt mode writes into the prompt (with a rough token estimate, characters / 4,
 * paid on every call). {@code nativeSchema} is what native mode sends as a request field: the provider enforces it and it is not part of the prompt text.
 */
public record SchemaInfo(String name, String description, String jsonSchema, int approxTokens, String nativeSchema) {}
