package com.aiengineering.plainllm;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

/**
 * The observations the plain and SDK engines emit, named exactly like the ones Spring AI and OkHttp emit.
 * <b>Why</b>: the lab page and the API journal read these names, so every engine shows up in them with model, tokens, and the HTTP step
 * (which is what lets the journal split a call into prepare / network / finish).
 */
public final class Spans {
    private Spans() {}

    /**
     * The model step ({@code gen_ai.client.operation}), labelled with the engine that makes the call ({@code plain} or {@code sdk}) so the API journal
     * can say "via plain Java". Each engine stamps its OWN spans: a global "current engine" label would be wrong for calls that bypass the switch.
     * Call {@link #modelDone} then {@code stop()}.
     */
    public static Observation model(ObservationRegistry registry, String engine, String model, int maxTokens, Double temperature) {
        return model(registry, "anthropic", engine, model, maxTokens, temperature);
    }

    /** Same, for any provider: {@code system} is the provider name the journal prints ("anthropic", "openai"); {@code maxTokens} null = not set. */
    public static Observation model(ObservationRegistry registry, String system, String engine, String model, Integer maxTokens, Double temperature) {
        Observation obs = Observation.createNotStarted("gen_ai.client.operation", registry)
                .lowCardinalityKeyValue("gen_ai.operation.name", "chat")
                .lowCardinalityKeyValue("gen_ai.system", system)
                .lowCardinalityKeyValue("app.llm.engine", engine)
                .lowCardinalityKeyValue("gen_ai.request.model", model);
        if (maxTokens != null) obs.highCardinalityKeyValue("gen_ai.request.max_tokens", String.valueOf(maxTokens));
        if (temperature != null) obs.highCardinalityKeyValue("gen_ai.request.temperature", String.valueOf(temperature));
        return obs.start();
    }

    /** The context key under which a call's prompt travels with its observation (read by the trace module for the "What the model received" view). */
    public static final String PROMPT_KEY = "app.prompt";

    /**
     * Attaches the prompt this call sends to its model observation, as layers ({@code kind} = system, memory or you; {@code text}).
     * <b>Why</b>: Spring AI has an advisor that sees the final prompt; the plain and SDK engines have none, so they hand it over here.
     * <b>How</b>: it goes into the observation's CONTEXT, not into a tag, so it never appears as a span attribute or in the journal.
     * Earlier turns are "memory", the last user turn is "you". {@code system} may be null.
     */
    public static void prompt(Observation obs, String system, java.util.List<Turn> turns) {
        if (obs == null || obs.isNoop()) return;
        java.util.List<java.util.Map<String, String>> layers = new java.util.ArrayList<>();
        if (system != null && !system.isBlank()) layers.add(java.util.Map.of("kind", "system", "text", system));
        int last = -1;
        for (int i = 0; i < turns.size(); i++) if ("user".equals(turns.get(i).role())) last = i;
        for (int i = 0; i < turns.size(); i++) {
            Turn t = turns.get(i);
            boolean you = i == last;
            layers.add(java.util.Map.of("kind", you ? "you" : "memory", "text", you ? t.content() : t.role() + ": " + t.content()));
        }
        obs.getContext().put(PROMPT_KEY, layers);
    }

    /** A call with only a user message (the OpenAI helpers). */
    public static void prompt(Observation obs, String userText) {
        prompt(obs, null, java.util.List.of(new Turn("user", userText)));
    }

    public static void modelDone(Observation obs, long inputTokens, long outputTokens, String stopReason) {
        modelDone(obs, inputTokens, outputTokens, stopReason, 0, 0);
    }

    /**
     * Same, with prompt-cache use. {@code uncachedInput} is what was billed at the normal input price; the total prompt is that plus what was read from
     * and written to the cache. The span reports the TOTAL as {@code gen_ai.usage.input_tokens} and the parts as {@code gen_ai.usage.cache_read.input_tokens}
     * / {@code cache_creation.input_tokens}, exactly like Spring AI's own span, so the journal reads all three engines the same way.
     */
    public static void modelDone(Observation obs, long uncachedInput, long outputTokens, String stopReason, long cacheRead, long cacheWrite) {
        if (cacheRead > 0 || cacheWrite > 0) {
            obs.highCardinalityKeyValue("gen_ai.usage.cache_read.input_tokens", String.valueOf(cacheRead));
            obs.highCardinalityKeyValue("gen_ai.usage.cache_creation.input_tokens", String.valueOf(cacheWrite));
        }
        long inputTokens = uncachedInput + cacheRead + cacheWrite;
        obs.highCardinalityKeyValue("gen_ai.usage.input_tokens", String.valueOf(inputTokens));
        obs.highCardinalityKeyValue("gen_ai.usage.output_tokens", String.valueOf(outputTokens));
        obs.highCardinalityKeyValue("gen_ai.response.finish_reasons", stopReason == null ? "" : stopReason);
    }

    /** One HTTP exchange ({@code http.client.requests}), a child of the model step when that step's scope is open. */
    public static Observation http(ObservationRegistry registry, String host, String method, String uri) {
        return Observation.createNotStarted("http.client.requests", registry)
                .lowCardinalityKeyValue("client.name", host)
                .lowCardinalityKeyValue("method", method)
                .lowCardinalityKeyValue("uri", uri)
                .start();
    }

    public static void httpDone(Observation obs, int status) {
        obs.lowCardinalityKeyValue("status", String.valueOf(status));
    }
}
