package com.aiengineering.plainllm;

import java.util.List;

/**
 * What to send: system text (may be null), the turns, an output cap, an optional temperature (null = provider default), an optional
 * {@code jsonSchema} and a {@code cache} flag.
 * <ul>
 *   <li>With a schema the PROVIDER enforces the reply's shape (Anthropic's {@code output_config.format}); without one the reply is free text.</li>
 *   <li>With {@code cache} the request carries a top-level {@code cache_control} (automatic prompt caching): the provider may reuse the prefix of a
 *       repeated prompt. Below the model's minimum length nothing is cached and there is no error; the usage fields show what happened.</li>
 * </ul>
 */
public record MessagesRequest(String system, List<Turn> turns, int maxTokens, Double temperature, String jsonSchema, boolean cache) {
    public MessagesRequest(String system, List<Turn> turns, int maxTokens, Double temperature, String jsonSchema) {
        this(system, turns, maxTokens, temperature, jsonSchema, false);
    }

    public MessagesRequest(String system, List<Turn> turns, int maxTokens, Double temperature) {
        this(system, turns, maxTokens, temperature, null, false);
    }

    public static MessagesRequest of(String system, String user, int maxTokens) {
        return new MessagesRequest(system, List.of(new Turn("user", user)), maxTokens, null, null, false);
    }
}
