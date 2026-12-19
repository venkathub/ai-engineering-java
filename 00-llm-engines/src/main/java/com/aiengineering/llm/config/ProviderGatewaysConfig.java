package com.aiengineering.llm.config;

import com.aiengineering.llm.chat.GatewayChats;
import com.aiengineering.llm.chat.OpenAiChat;
import com.aiengineering.providers.ProviderCatalog;
import com.aiengineering.plainllm.engine.EngineSwitch;
import com.aiengineering.plainllm.model.ModelFallback;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;
import org.springframework.core.env.Environment;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>What</b>: builds one {@link OpenAiChat} per entry under {@code lab.gateways} (an OpenAI-compatible server with an API key) so the PROVIDER switch of an app
 * can offer them next to Claude and OpenAI. <b>When</b>: only when {@code lab.provider-switch.gateways=true} (modules 02 and 03 set it). Module 01 builds
 * its own gateway providers for its comparison tab and must not get a second copy, so it leaves this off. <b>Defaults</b>: OpenCode and AICredits
 * from {@code llm-engines-gateways-defaults.properties} (an entry with a blank key is skipped, so a missing key never shows as a failing choice).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(name = "org.springframework.ai.openai.OpenAiChatModel")
@ConditionalOnProperty(name = "lab.provider-switch.gateways", havingValue = "true")
@PropertySource("classpath:llm-engines-gateways-defaults.properties")
class ProviderGatewaysConfig {
    private static final Logger LOG = LoggerFactory.getLogger(ProviderGatewaysConfig.class);

    /** One {@code lab.gateways.<id>} block. Binding is relaxed: {@code api-key} fills {@code apiKey}. */
    record Props(String apiKey, String baseUrl, String model, String displayName, String sessionId, List<String> fallbacks) {}

    @Bean
    GatewayChats gatewayChats(Environment env, EngineSwitch engines, ObservationRegistry registry) {
        Binder binder = Binder.get(env);
        Map<String, Props> configured = binder.bind("lab.gateways", Bindable.mapOf(String.class, Props.class)).orElse(Map.of());
        var http = new OpenAiGateway.Http(binder.bind("lab.http.connect-timeout-ms", Integer.class).orElse(5000),
                binder.bind("lab.http.read-timeout-ms", Integer.class).orElse(60000),
                binder.bind("lab.http.max-attempts", Integer.class).orElse(3),
                binder.bind("lab.http.retry-backoff-ms", Long.class).orElse(400L));
        ModelFallback.Mode mode = ModelFallback.Mode.parse(binder.bind("lab.models.mode", String.class).orElse("auto"));
        String file = binder.bind("lab.models.state-file", String.class).orElse("");
        Path stateFile = file.isBlank() ? null : Path.of(file.strip());
        Map<String, OpenAiChat> chats = new LinkedHashMap<>();
        Map<String, String> labels = new LinkedHashMap<>();
        for (var e : new LinkedHashMap<>(configured).entrySet()) {
            String id = e.getKey();
            Props p = e.getValue();
            if (blank(p.apiKey())) continue;                                   // no key, no provider
            if (blank(p.model()) || blank(p.baseUrl())) {
                LOG.warn("gateway '{}' has a key but no model or base-url: skipped", id);
                continue;
            }
            Map<String, String> headers = new LinkedHashMap<>();
            var spec = ProviderCatalog.find(id);
            if (spec != null && spec.sessionHeader() != null) {
                // a gateway that routes on (OpenCode Go: requires) a stable id per conversation: one per app run is enough for the lab
                headers.put(spec.sessionHeader(), blank(p.sessionId()) ? "ses_lab" + UUID.randomUUID().toString().replace("-", "").substring(0, 16) : p.sessionId());
            }
            var built = OpenAiGateway.create(new OpenAiGateway.Spec(id, p.apiKey(), p.baseUrl(), p.model(), headers, p.fallbacks() == null ? List.of() : p.fallbacks()),
                    http, engines, registry, mode, stateFile);
            chats.put(id, built.chat());
            labels.put(id, blank(p.displayName()) ? ProviderCatalog.displayName(id) : p.displayName());
        }
        return chats.isEmpty() ? GatewayChats.NONE : new GatewayChats(chats, labels);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
