package com.aiengineering.llm.chat;

import java.util.List;

/**
 * What the application asks an LLM to do. Every option is optional: {@code system} (rules), {@code maxTokens} (answer cap),
 * {@code temperature}, {@code jsonSchema}, {@code cache}. An adapter applies what its provider supports.
 * <p>
 * {@code jsonSchema} = provider-NATIVE structured output: the provider constrains the reply to this JSON schema (Anthropic's
 * {@code output_config.format}), so the text that comes back is valid JSON of that shape. Without it the reply is free text and any schema
 * goes into the prompt as plain words (module 03's "prompt" mode). The schema must be in the strict form ({@code RecordSchema.strictOf}).
 * <p>
 * {@code cache} = ask for PROMPT CACHING: the provider may reuse the prefix of a repeated prompt at a lower price. A prompt shorter than the
 * model's minimum is simply not cached (no error); {@link ChatOutcome#cacheReadTokens()} shows what happened.
 */
public record ChatRequest(String system, List<Msg> messages, Integer maxTokens, Double temperature, String jsonSchema, boolean cache) {
    /** Without caching. */
    public ChatRequest(String system, List<Msg> messages, Integer maxTokens, Double temperature, String jsonSchema) {
        this(system, messages, maxTokens, temperature, jsonSchema, false);
    }

    /** Without a schema. */
    public ChatRequest(String system, List<Msg> messages, Integer maxTokens, Double temperature) {
        this(system, messages, maxTokens, temperature, null, false);
    }

    /** Without a temperature: the provider's default applies. */
    public ChatRequest(String system, List<Msg> messages, Integer maxTokens) {
        this(system, messages, maxTokens, null, null, false);
    }

    public static ChatRequest ofUser(String system, String text) {
        return new ChatRequest(system, List.of(new Msg("user", text)), null, null, null, false);
    }

    /** The same request, with the provider asked to enforce this JSON schema on the reply. */
    public ChatRequest withSchema(String jsonSchema) {
        return new ChatRequest(system, messages, maxTokens, temperature, jsonSchema, cache);
    }

    /** The same request, with prompt caching asked for. */
    public ChatRequest withCache() {
        return new ChatRequest(system, messages, maxTokens, temperature, jsonSchema, true);
    }
}
