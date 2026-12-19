package com.aiengineering.llm.config;

import com.aiengineering.llm.chat.OpenAiChat;
import com.aiengineering.llm.fallback.ModelFallbackOpenAiChat;
import com.aiengineering.llm.plain.PlainOpenAiChat;
import com.aiengineering.llm.sdk.SdkOpenAiChat;
import com.aiengineering.llm.springai.SpringAiOpenAiChat;
import com.aiengineering.plainllm.OpenAiChatCompletions;
import com.aiengineering.plainllm.engine.EngineRouter;
import com.aiengineering.plainllm.engine.EngineSwitch;
import com.aiengineering.plainllm.model.ModelFallback;
import com.aiengineering.plainllm.model.ModelRef;
import com.aiengineering.plainllm.model.OpenAiModels;
import com.aiengineering.sdkllm.OpenAiSdk;
import io.micrometer.observation.ObservationRegistry;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Builds a ready-to-use {@link OpenAiChat} for ANY OpenAI-compatible server (OpenCode, AICredits, Groq, Ollama...).
 * <ul>
 *   <li><b>What</b>: one client per engine (Spring AI, plain Java, official SDK), a router that follows the engine switch, and the retired-model
 *       fallback, all wired to one {@link ModelRef}.</li>
 *   <li><b>Why here</b>: "how to reach an OpenAI-style server" is LLM plumbing. The topic module only decides WHICH servers to offer (configuration).</li>
 *   <li><b>When</b>: used by module 01 for each {@code lab.gateways} entry; the same call works for any new provider.</li>
 * </ul>
 */
public final class OpenAiGateway {
    private OpenAiGateway() {}

    /** Where and how to connect. {@code baseUrl} has no {@code /v1}: the clients add it. {@code headers} are sent on every request. */
    public record Spec(String id, String apiKey, String baseUrl, String model, Map<String, String> headers, List<String> fallbacks) {}

    /** The HTTP knobs shared by every provider ({@code lab.http.*}). */
    public record Http(int connectMs, int readMs, int attempts, long backoffMs) {}

    /** What was built: the chat to call and the holder of its current model. */
    public record Built(OpenAiChat chat, ModelRef model) {}

    public static Built create(Spec spec, Http http, EngineSwitch engines, ObservationRegistry registry, ModelFallback.Mode mode, Path stateFile) {
        var connect = Duration.ofMillis(http.connectMs());
        var read = Duration.ofMillis(http.readMs());
        ModelRef model = new ModelRef(spec.id(), spec.model(), stateFile);

        var plain = new PlainOpenAiChat(new OpenAiChatCompletions(spec.id(), spec.apiKey(), spec.model(), spec.baseUrl(), connect, read,
                http.attempts(), http.backoffMs(), registry).withHeaders(spec.headers()).withModel(model));
        var sdk = new SdkOpenAiChat(new OpenAiSdk(spec.id(), spec.apiKey(), spec.model(), spec.baseUrl(), connect, read,
                Math.max(0, http.attempts() - 1), registry).withHeaders(spec.headers()).withModel(model));
        // Spring AI's client appends only "/chat/completions", so its base URL must already end in /v1 (the other two clients add /v1 themselves).
        var springai = new SpringAiOpenAiChat(spec.apiKey(), spec.model(), spec.baseUrl().replaceAll("/+$", "") + "/v1", http.readMs(), http.attempts(), registry)
                .withHeaders(spec.headers()).withModel(model);
        OpenAiChat routed = EngineRouter.route(OpenAiChat.class, engines, Map.of("springai", springai, "plain", plain, "sdk", sdk));

        var lister = new OpenAiModels(spec.baseUrl(), spec.apiKey(), spec.headers(), connect, read);
        var fallback = new ModelFallback(model, lister::list, spec.fallbacks(), mode);
        return new Built(new ModelFallbackOpenAiChat(routed, fallback), model);
    }
}
