package com.aiengineering.structured_output.domain.port;

/** Produces the JSON schema for a Java type, the same way the structured-output call does. Free: no model involved. */
public interface SchemaProvider {
    String jsonSchema(Class<?> type);
}
