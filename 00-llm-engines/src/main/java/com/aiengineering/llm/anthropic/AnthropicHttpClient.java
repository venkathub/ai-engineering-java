package com.aiengineering.llm.anthropic;

import com.aiengineering.llm.capability.Completion;
import com.aiengineering.llm.capability.ModelCatalog;
import com.aiengineering.llm.capability.ModelEntry;
import com.aiengineering.llm.capability.ModelInfo;
import com.aiengineering.llm.capability.ProbeResult;
import com.aiengineering.llm.capability.SamplingGateway;
import com.aiengineering.llm.capability.TokenCounter;
import com.aiengineering.plainllm.model.ModelRef;
import com.aiengineering.labguards.Redact;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * <b>Adapter</b>: what Spring AI does not wrap, asked straight to the Anthropic HTTP API.
 *
 * <ul>
 *   <li><b>What</b>: implements three narrow ports: {@link ModelCatalog} (models and their limits), {@link TokenCounter}
 *       (free token counts) and {@link SamplingGateway} (apply / probe temperature, top-p, top-k).</li>
 *   <li><b>Why</b>: these answer "context window", "tokens" and "temperature" with the provider's own numbers instead of
 *       constants that go stale. Sampling goes direct because Spring AI 2.1.1 drops those options for Claude.</li>
 *   <li><b>Where</b>: {@code GET /v1/models}, {@code POST /v1/messages/count_tokens}, {@code POST /v1/messages}.</li>
 *   <li><b>Who</b>: the API key comes from the property Spring AI uses and never leaves this class: it is not logged and
 *       error text is run through {@link Redact}.</li>
 *   <li><b>How</b>: Spring's {@link RestClient}. Probes send {@code max_tokens=1} so an accepted request costs almost nothing.
 *       Model info and the model list are cached for 10 minutes.</li>
 *   <li><b>Resilience</b>: connect and read timeouts ({@code lab.http.*}), and up to {@code lab.http.max-attempts} tries with growing pauses
 *       on 429, 5xx (including Anthropic's 529 "overloaded") and network errors. A 4xx such as "temperature is deprecated" is a real answer and is never retried.</li>
 *   <li><b>Tracing</b>: each generation is wrapped in a Micrometer observation named like Spring AI's own ({@code gen_ai.client.operation}), so the
 *       journey, timeline and token counters of the page show these direct calls too.</li>
 * </ul>
 */
@Component
public class AnthropicHttpClient implements ModelCatalog, TokenCounter, SamplingGateway {
    private static final Logger log = LoggerFactory.getLogger(AnthropicHttpClient.class);
    private static final long CACHE_MS = 10 * 60 * 1000L;
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {};

    private static final String SPAN = "gen_ai.client.operation";

    private final RestClient http;
    private final ModelRef model;
    private final int maxTokens;
    private final int maxAttempts;
    private final long backoffMs;
    private final ObservationRegistry registry;
    private volatile ModelInfo cachedInfo;
    private volatile long cachedInfoAt;
    private volatile List<ModelEntry> cachedList;
    private volatile long cachedListAt;

    /** For tests and plain use: a fixed model name. */
    public AnthropicHttpClient(String apiKey, String model, int maxTokens, String baseUrl, int connectTimeoutMs, int readTimeoutMs,
                               int maxAttempts, long backoffMs, RestClient.Builder builder, ObservationRegistry registry) {
        this(apiKey, new ModelRef("anthropic", model), maxTokens, baseUrl, connectTimeoutMs, readTimeoutMs, maxAttempts, backoffMs, builder, registry);
    }

    @Autowired   // two constructors: tell Spring which one it may call
    public AnthropicHttpClient(@Value("${spring.ai.anthropic.api-key:}") String apiKey,
                               ModelRef anthropicModelRef,
                               @Value("${spring.ai.anthropic.chat.options.max-tokens:4096}") int maxTokens,
                               @Value("${lab.anthropic.base-url:https://api.anthropic.com}") String baseUrl,
                               @Value("${lab.http.connect-timeout-ms:5000}") int connectTimeoutMs,
                               @Value("${lab.http.read-timeout-ms:60000}") int readTimeoutMs,
                               @Value("${lab.http.max-attempts:3}") int maxAttempts,
                               @Value("${lab.http.retry-backoff-ms:400}") long backoffMs,
                               RestClient.Builder builder,
                               ObservationRegistry registry) {
        this.model = anthropicModelRef;
        this.maxTokens = maxTokens;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.backoffMs = Math.max(0, backoffMs);
        this.registry = registry;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        this.http = builder.baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("x-api-key", apiKey)
                .defaultHeader("anthropic-version", "2023-06-01")
                .build();
    }

    // ---------------------------------------------------------------- ModelCatalog
    @Override public String configuredModel() { return model.get(); }

    @Override public int configuredMaxTokens() { return maxTokens; }

    @Override
    public ModelInfo info() {
        if (cachedInfo != null && System.currentTimeMillis() - cachedInfoAt < CACHE_MS) return cachedInfo;
        try {
            Map<String, Object> r = send(() -> http.get().uri("/v1/models/{id}", model.get()).retrieve().body(MAP));
            log.debug("model info: {} max_input_tokens={} max_tokens={}", model.get(), r.get("max_input_tokens"), r.get("max_tokens"));
            cachedInfo = new ModelInfo(String.valueOf(r.get("display_name")), asLong(r.get("max_input_tokens")), asLong(r.get("max_tokens")), null);
            cachedInfoAt = System.currentTimeMillis();
            return cachedInfo;
        } catch (RestClientResponseException e) {
            return new ModelInfo(null, null, null, upstream(e));
        } catch (RuntimeException e) {
            return new ModelInfo(null, null, null, Redact.message(e));
        }
    }

    @Override
    public List<ModelEntry> list() {
        if (cachedList != null && System.currentTimeMillis() - cachedListAt < CACHE_MS) return cachedList;
        try {
            Map<String, Object> r = send(() -> http.get().uri("/v1/models?limit=100").retrieve().body(MAP));
            List<ModelEntry> out = new ArrayList<>();
            if (r != null && r.get("data") instanceof List<?> data) {
                for (Object o : data) {
                    if (o instanceof Map<?, ?> m && m.get("id") != null) out.add(new ModelEntry(String.valueOf(m.get("id")), String.valueOf(m.get("display_name"))));
                }
            }
            cachedList = out;
            cachedListAt = System.currentTimeMillis();
            return out;
        } catch (RestClientResponseException e) {
            throw new IllegalStateException(upstream(e));
        }
    }

    // ---------------------------------------------------------------- TokenCounter
    @Override
    public long count(String system, String text) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model.get());
        if (system != null && !system.isBlank()) body.put("system", system);
        body.put("messages", List.of(Map.of("role", "user", "content", text)));
        try {
            Map<String, Object> r = send(() -> http.post().uri("/v1/messages/count_tokens").header("content-type", "application/json").body(body).retrieve().body(MAP));
            return asLong(r.get("input_tokens"));
        } catch (RestClientResponseException e) {
            throw new IllegalStateException(upstream(e));
        }
    }

    // ---------------------------------------------------------------- SamplingGateway
    /** Tries each sampling parameter at a non-default value and reports whether the API accepts it. */
    @Override
    public List<ProbeResult> probe(String modelId) {
        Object[][] params = {{"temperature", 0.5}, {"top_p", 0.5}, {"top_k", 5}};
        List<ProbeResult> out = new ArrayList<>();
        for (Object[] p : params) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", modelId);
            body.put("max_tokens", 1);
            body.put("messages", List.of(Map.of("role", "user", "content", "Hi")));
            body.put((String) p[0], p[1]);
            try {
                traced(modelId, body, obs -> send(() -> http.post().uri("/v1/messages").header("content-type", "application/json").body(body).retrieve().body(MAP)));
                out.add(new ProbeResult((String) p[0], String.valueOf(p[1]), true, "accepted"));
            } catch (RestClientResponseException e) {
                out.add(new ProbeResult((String) p[0], String.valueOf(p[1]), false, upstream(e)));
            } catch (RuntimeException e) {
                out.add(new ProbeResult((String) p[0], String.valueOf(p[1]), false, Redact.message(e)));
            }
            log.debug("sampling probe: {} {}={} -> {}", modelId, p[0], p[1], out.get(out.size() - 1).accepted() ? "accepted" : "rejected");
        }
        return out;
    }

    /**
     * One real generation with sampling parameters set. Whatever the API rejects (a model that refuses the parameter, or
     * both temperature and top_p together) comes back as its own error message.
     */
    @Override
    public Completion sample(String modelId, String prompt, Double temperature, Double topP, int maxOut) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", modelId);
        body.put("max_tokens", maxOut);
        if (temperature != null) body.put("temperature", temperature);
        if (topP != null) body.put("top_p", topP);
        body.put("messages", List.of(Map.of("role", "user", "content", prompt)));
        long t0 = System.nanoTime();
        try {
            return traced(modelId, body, obs -> finishSample(obs, modelId, temperature, topP, t0,
                    send(() -> http.post().uri("/v1/messages").header("content-type", "application/json").body(body).retrieve().body(MAP))));
        } catch (RestClientResponseException e) {
            throw new IllegalStateException(upstream(e));
        }
    }

    private static Completion finishSample(Observation obs, String modelId, Double temperature, Double topP, long t0, Map<String, Object> r) {
        StringBuilder text = new StringBuilder();
        if (r.get("content") instanceof List<?> blocks) {
            for (Object b : blocks) {
                if (b instanceof Map<?, ?> bm && "text".equals(bm.get("type")) && bm.get("text") != null) text.append(bm.get("text"));
            }
        }
        Long in = null, out = null;
        if (r.get("usage") instanceof Map<?, ?> u) { in = asLong(u.get("input_tokens")); out = asLong(u.get("output_tokens")); }
        if (in != null) obs.highCardinalityKeyValue("gen_ai.usage.input_tokens", String.valueOf(in));
        if (out != null) obs.highCardinalityKeyValue("gen_ai.usage.output_tokens", String.valueOf(out));
        obs.highCardinalityKeyValue("gen_ai.response.finish_reasons", String.valueOf(r.get("stop_reason")));
        long ms = (System.nanoTime() - t0) / 1_000_000;
        log.debug("direct sample: model={} temperature={} top_p={} -> {} in, {} out, {} ms", modelId, temperature, topP, in, out, ms);
        return new Completion(modelId, temperature, topP, text.toString(), in, out, String.valueOf(r.get("stop_reason")), ms);
    }

    /** Runs one generation inside a span so the trace shows it like a ChatClient call. */
    private <T> T traced(String modelId, Map<String, Object> body, Function<Observation, T> work) {
        Observation obs = Observation.createNotStarted(SPAN, registry)
                .lowCardinalityKeyValue("gen_ai.operation.name", "chat")
                .lowCardinalityKeyValue("gen_ai.system", "anthropic")
                .lowCardinalityKeyValue("gen_ai.request.model", modelId);
        for (String k : new String[]{"temperature", "top_p", "top_k", "max_tokens"}) {
            if (body.get(k) != null) obs.highCardinalityKeyValue("gen_ai.request." + k, String.valueOf(body.get(k)));
        }
        obs.start();
        try {
            return work.apply(obs);
        } catch (RuntimeException e) {
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    /** Timeouts are set on the client; this adds the retries. Only failures that can succeed later are retried. */
    private <T> T send(Supplier<T> call) {
        for (int attempt = 1; ; attempt++) {
            try {
                return call.get();
            } catch (RestClientResponseException e) {
                if (attempt >= maxAttempts || !retryable(e.getStatusCode().value())) throw e;
                log.warn("Anthropic answered HTTP {}; retry {} of {}", e.getStatusCode().value(), attempt, maxAttempts - 1);
                pause(attempt, e.getResponseHeaders() == null ? null : e.getResponseHeaders().getFirst("retry-after"));
            } catch (RestClientException e) {
                // Connection refused / reset / timed out. A read timeout that fires while the body is being read arrives as a plain
                // RestClientException with an IOException inside (found by AnthropicHttpClientTest), so look at the cause, not just the type.
                if (!isNetworkFailure(e)) throw e;
                if (attempt >= maxAttempts) {
                    // Say what happened in plain words; the raw Spring message talks about Java types and means nothing to a learner.
                    log.warn("Anthropic call failed after {} attempt(s): {}", attempt, e.toString());
                    throw new IllegalStateException("Anthropic did not answer (timeout or network error) after " + attempt + " attempt(s).", e);
                }
                log.warn("Anthropic call failed ({}); retry {} of {}", e.getClass().getSimpleName(), attempt, maxAttempts - 1);
                pause(attempt, null);
            }
        }
    }

    private static boolean isNetworkFailure(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) if (t instanceof java.io.IOException) return true;
        return false;
    }

    static boolean retryable(int status) {
        return status == 408 || status == 429 || status == 500 || status == 502 || status == 503 || status == 504 || status == 529;
    }

    private void pause(int attempt, String retryAfterSeconds) {
        long ms = backoffMs * (1L << (attempt - 1));
        try {
            if (retryAfterSeconds != null) ms = Math.max(ms, Math.min(5_000, Long.parseLong(retryAfterSeconds.trim()) * 1000));
        } catch (NumberFormatException ignore) {
            // keep the computed backoff
        }
        try {
            Thread.sleep(Math.min(ms, 5_000));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting to retry");
        }
    }

    // ---------------------------------------------------------------- helpers
    private static Long asLong(Object o) {
        return o instanceof Number n ? n.longValue() : null;
    }

    private static String upstream(RestClientResponseException e) {
        try {
            Map<?, ?> b = e.getResponseBodyAs(Map.class);
            if (b != null && b.get("error") instanceof Map<?, ?> m && m.get("message") != null) {
                return Redact.text(String.valueOf(m.get("message")));
            }
        } catch (RuntimeException ignore) {
            // fall through to the status code
        }
        return "HTTP " + e.getStatusCode().value();
    }
}
