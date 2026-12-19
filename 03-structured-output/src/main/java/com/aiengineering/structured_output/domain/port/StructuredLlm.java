package com.aiengineering.structured_output.domain.port;

import com.aiengineering.structured_output.domain.model.Extracted;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;

import java.util.List;

/**
 * What the domain needs from "an LLM that returns typed objects". The adapter appends the JSON schema, calls the model, parses the reply.
 * Throws {@link UnparseableOutput} when the reply is not valid for the type; any other exception is an upstream failure.
 */
public interface StructuredLlm {
    <T> Extracted<T> one(String system, String user, Class<T> type);

    <T> Extracted<List<T>> many(String system, String user, Class<T> type);
}
