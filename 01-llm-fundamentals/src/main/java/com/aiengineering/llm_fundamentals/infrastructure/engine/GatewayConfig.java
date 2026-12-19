package com.aiengineering.llm_fundamentals.infrastructure.engine;

import com.aiengineering.llm.config.OpenAiGateway;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.domain.port.GatewayProviders;
import com.aiengineering.llm_fundamentals.infrastructure.openai.GatewayChatProvider;
import com.aiengineering.plainllm.engine.EngineSwitch;
import com.aiengineering.plainllm.model.ModelFallback;
import com.aiengineering.providers.ProviderCatalog;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Builds one {@link ChatProvider} for every entry under {@code lab.gateways} in {@code application.yml}.
 * <ul>
 *   <li><b>What</b>: a gateway is an OpenAI-compatible server (OpenCode, AICredits, Groq, Together, a local Ollama...). Each entry becomes a
 *       provider with its own base URL, key and model, built on the same three engines (Spring AI, plain Java, official OpenAI SDK) and routed
 *       by the same engine switch.</li>
 *   <li><b>How to add one</b>: only configuration. Add a block under {@code lab.gateways}:
 *       <pre>  groq:
 *     api-key: ${GROQ_API_KEY:}
 *     base-url: https://api.groq.com/openai     # without /v1: the clients add it
 *     model: llama-3.3-70b-versatile
 *     display-name: Groq                          # optional; a name in {@link ProviderCatalog} is used if present
 *     fallbacks: other-model-1,other-model-2      # optional; tried first if the model is retired</pre>
 *       Optionally add a line to {@link ProviderCatalog} so its key format is scrubbed from logs and its name reads well in the journal.</li>
 *   <li><b>When</b>: an entry with a blank {@code api-key} is skipped, so a missing key never shows as a failing row.</li>
 *   <li><b>Retired models</b>: each gateway has a {@link ModelRef}; if the gateway says the model is gone, the newest model of the same kind
 *       from its own {@code /v1/models} list replaces it for all three engines (see {@code ModelFallbackOpenAiChat}).</li>
 *   <li><b>Why here</b>: this is the one package allowed to know all three engines, and building a gateway means building one client per engine.</li>
 * </ul>
 */
@Configuration
class GatewayConfig {
    private static final Logger LOG = LoggerFactory.getLogger(GatewayConfig.class);

    /** One {@code lab.gateways.<id>} block. Binding is relaxed: {@code api-key} fills {@code apiKey}. */
    record Props(String apiKey, String baseUrl, String model, String displayName, String sessionId, List<String> fallbacks) {}

    @Bean
    GatewayProviders gatewayProviders(Environment env, EngineSwitch engines, ObservationRegistry registry) {
        Binder binder = Binder.get(env);
        Map<String, Props> configured = binder.bind("lab.gateways", Bindable.mapOf(String.class, Props.class)).orElse(Map.of());
        int connectMs = binder.bind("lab.http.connect-timeout-ms", Integer.class).orElse(5000);
        int readMs = binder.bind("lab.http.read-timeout-ms", Integer.class).orElse(60000);
        int attempts = binder.bind("lab.http.max-attempts", Integer.class).orElse(3);
        long backoffMs = binder.bind("lab.http.retry-backoff-ms", Long.class).orElse(400L);
        ModelFallback.Mode mode = ModelFallback.Mode.parse(binder.bind("lab.models.mode", String.class).orElse("auto"));
        Path stateFile = statePath(binder.bind("lab.models.state-file", String.class).orElse(""));

        List<ChatProvider> out = new ArrayList<>();
        for (var e : new LinkedHashMap<>(configured).entrySet()) {
            String id = e.getKey();
            Props p = e.getValue();
            if (p.apiKey() == null || p.apiKey().isBlank()) continue;                        // no key, no provider
            if (blank(p.model()) || blank(p.baseUrl())) {
                LOG.warn("gateway '{}' has a key but no model or base-url: skipped", id);
                continue;
            }
            out.add(build(id, p, engines, registry, connectMs, readMs, attempts, backoffMs, mode, stateFile));
        }
        return new GatewayProviders(List.copyOf(out));
    }

    private static Path statePath(String file) { return blank(file) ? null : Path.of(file.strip()); }

    private static boolean blank(String s) { return s == null || s.isBlank(); }

    private static ChatProvider build(String id, Props p, EngineSwitch engines, ObservationRegistry registry,
                                      int connectMs, int readMs, int attempts, long backoffMs, ModelFallback.Mode mode, Path stateFile) {
        Map<String, String> headers = new LinkedHashMap<>();
        var spec = ProviderCatalog.find(id);
        if (spec != null && spec.sessionHeader() != null) {
            // A gateway that routes (OpenCode Go: requires) a stable id per conversation: one per app run is enough for the lab.
            headers.put(spec.sessionHeader(), blank(p.sessionId()) ? "ses_lab" + UUID.randomUUID().toString().replace("-", "").substring(0, 16) : p.sessionId());
        }
        String label = !blank(p.displayName()) ? p.displayName() : ProviderCatalog.displayName(id);
        var built = OpenAiGateway.create(new OpenAiGateway.Spec(id, p.apiKey(), p.baseUrl(), p.model(), headers, p.fallbacks() == null ? List.of() : p.fallbacks()),
                new OpenAiGateway.Http(connectMs, readMs, attempts, backoffMs), engines, registry, mode, stateFile);
        return new GatewayChatProvider(id, label, built.model(), built.chat());
    }
}
