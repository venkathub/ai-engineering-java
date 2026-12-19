package com.aiengineering.structured_output.domain.port;

/** Produces the JSON schema for a Java type, the same way the structured-output call does. Free: no model involved. */
public interface SchemaProvider {
    /** The schema as it is WRITTEN INTO THE PROMPT in prompt mode (and costs input tokens on every call). */
    String jsonSchema(Class<?> type);

    /** The STRICT schema as it is SENT AS A REQUEST FIELD in native mode ({@code additionalProperties:false}, every key required, null as {@code anyOf}). */
    String nativeSchema(Class<?> type);
}
