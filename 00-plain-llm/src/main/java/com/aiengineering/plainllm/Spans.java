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

    public static void modelDone(Observation obs, long inputTokens, long outputTokens, String stopReason) {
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
