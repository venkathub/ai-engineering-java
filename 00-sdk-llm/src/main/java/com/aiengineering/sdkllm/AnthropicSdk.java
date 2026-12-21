package com.aiengineering.sdkllm;

import java.util.function.Supplier;
import com.aiengineering.plainllm.LlmHttpException;
import com.aiengineering.plainllm.MessagesRequest;
import com.aiengineering.plainllm.Reply;
import com.aiengineering.plainllm.Turn;
import com.aiengineering.plainllm.Spans;
import com.aiengineering.providers.ProviderCatalog;
import com.anthropic.client.AnthropicClient;
import com.anthropic.client.AnthropicClientImpl;
import com.anthropic.core.ClientOptions;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.aiengineering.plainllm.tools.ToolCall;
import com.aiengineering.plainllm.tools.ToolMessagesRequest;
import com.aiengineering.plainllm.tools.ToolReply;
import com.aiengineering.plainllm.tools.ToolTurn;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.TextBlockParam;
import com.anthropic.models.messages.Tool;
import com.anthropic.models.messages.ToolChoiceAny;
import com.anthropic.models.messages.ToolChoiceAuto;
import com.anthropic.models.messages.ToolChoiceNone;
import com.anthropic.models.messages.ToolChoiceTool;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlockParam;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

import java.time.Duration;
import java.util.regex.Pattern;

/**
 * The OFFICIAL Anthropic Java SDK, driven directly: no Spring, no Spring AI.
 * <ul>
 *   <li><b>What</b>: the same job as {@code AnthropicMessages} (plain HTTP) and Spring AI's chat model, done with the vendor's own typed client.</li>
 *   <li><b>What the SDK adds over plain HTTP</b>: typed request/response classes (no hand-written JSON), built-in retries with backoff,
 *       typed errors ({@code AnthropicServiceException} with a status code), and streaming events as objects.</li>
 *   <li><b>What it still leaves to you</b>: prompt templates, structured-output schemas, tracing and the lab's guards. Spring AI adds those.</li>
 *   <li><b>Which transport</b>: {@link JdkSdkTransport}, because the SDK's own OkHttp artifact is not in the offline Maven cache.</li>
 *   <li><b>Who calls it</b>: {@code SdkLlmChat} in module {@code 00-llm-engines}. It returns the same {@link Reply} the plain engine returns.</li>
 * </ul>
 */
public final class AnthropicSdk {
    private static final Pattern KEY_LIKE = ProviderCatalog.keyPattern(8, "A-Za-z0-9_\\-");

    private final String apiKey;
    private volatile Supplier<String> model;
    private final String baseUrl;
    private final Duration connectTimeout;
    private final Duration readTimeout;
    private final int maxRetries;
    private final ObservationRegistry registry;
    private volatile AnthropicClient client;

    /**
     * @param maxRetries the SDK's own retry budget (429, 5xx, network errors); 0 means one attempt
     */
    public AnthropicSdk(String apiKey, String model, String baseUrl, Duration connectTimeout, Duration readTimeout, int maxRetries, ObservationRegistry registry) {
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = () -> model;
        this.baseUrl = baseUrl;
        this.connectTimeout = connectTimeout;
        this.readTimeout = readTimeout;
        this.maxRetries = maxRetries;
        this.registry = registry == null ? ObservationRegistry.NOOP : registry;
    }

    /**
     * Built on first use, not at start-up: the app must boot without a key (the engine can be switched to one that needs none, and the free
     * buttons still work). A missing key then fails the call with a clear message instead of failing the whole application.
     */
    /** Reads the model from a shared holder on every call, so a retired model can be replaced while the app runs (see {@code ModelRef}). */
    public AnthropicSdk withModel(Supplier<String> model) {
        this.model = model;
        return this;
    }

    private AnthropicClient client() {
        AnthropicClient c = client;
        if (c != null) return c;
        synchronized (this) {
            if (client == null) {
                if (apiKey.isBlank()) throw new LlmHttpException(401, "No Anthropic API key is set (ANTHROPIC_API_KEY), so the SDK engine cannot call the model.", null);
                ClientOptions.Builder options = ClientOptions.builder()
                        .httpClient(new JdkSdkTransport(connectTimeout, readTimeout, registry))
                        .checkJacksonVersionCompatibility(false)       // the SDK brings Jackson 2 next to Spring's Jackson 3
                        .timeout(readTimeout)
                        .maxRetries(maxRetries)
                        .putHeader("x-api-key", apiKey)                // the key travels only in this header and is never logged
                        .putHeader("anthropic-version", "2023-06-01");
                if (baseUrl != null && !baseUrl.isBlank()) options.baseUrl(baseUrl);
                client = new AnthropicClientImpl(options.build());
            }
            return client;
        }
    }

    public Reply send(MessagesRequest req) {
        Observation obs = Spans.model(registry, "sdk", model.get(), req.maxTokens(), req.temperature());
        Spans.prompt(obs, req.system(), req.turns());
        try (Observation.Scope ignored = obs.openScope()) {
            Message m = client().messages().create(params(req));
            String text = m.content().stream().flatMap(b -> b.text().stream()).map(t -> t.text()).reduce("", String::concat);
            String stop = m.stopReason().map(s -> s.asString()).orElse("");
            Spans.modelDone(obs, m.usage().inputTokens(), m.usage().outputTokens(), stop,
                    m.usage().cacheReadInputTokens().orElse(0L), m.usage().cacheCreationInputTokens().orElse(0L));
            return new Reply(text, m.usage().inputTokens(), m.usage().outputTokens(), stop,
                    m.usage().cacheReadInputTokens().orElse(0L), m.usage().cacheCreationInputTokens().orElse(0L));
        } catch (AnthropicServiceException e) {
            obs.error(e);
            throw new LlmHttpException(e.statusCode(), "Anthropic answered HTTP " + e.statusCode() + ": " + scrub(e.getMessage()), e);
        } catch (AnthropicException e) {
            obs.error(e);
            throw new LlmHttpException(0, "Anthropic SDK call failed: " + scrub(e.getMessage()), e);
        } finally {
            obs.stop();
        }
    }

    /** Streams text deltas to {@code onText}; returns the totals when the stream ends. */
    public Reply stream(MessagesRequest req, java.util.function.Consumer<String> onText) {
        Observation obs = Spans.model(registry, "sdk", model.get(), req.maxTokens(), req.temperature());
        Spans.prompt(obs, req.system(), req.turns());
        StringBuilder all = new StringBuilder();
        long[] tokens = new long[4];   // in, out, cache read, cache write
        String[] stop = {""};
        try (Observation.Scope ignored = obs.openScope();
             var response = client().messages().createStreaming(params(req))) {
            response.stream().forEach(ev -> {
                ev.messageStart().ifPresent(s -> {
                    tokens[0] = s.message().usage().inputTokens();
                    tokens[2] = s.message().usage().cacheReadInputTokens().orElse(0L);
                    tokens[3] = s.message().usage().cacheCreationInputTokens().orElse(0L);
                });
                ev.contentBlockDelta().flatMap(d -> d.delta().text()).ifPresent(t -> {
                    all.append(t.text());
                    onText.accept(t.text());
                });
                ev.messageDelta().ifPresent(d -> {
                    tokens[1] = d.usage().outputTokens();
                    d.delta().stopReason().ifPresent(s -> stop[0] = s.asString());
                });
            });
            Spans.modelDone(obs, tokens[0], tokens[1], stop[0], tokens[2], tokens[3]);
            return new Reply(all.toString(), tokens[0], tokens[1], stop[0], tokens[2], tokens[3]);
        } catch (AnthropicServiceException e) {
            obs.error(e);
            throw new LlmHttpException(e.statusCode(), "Anthropic answered HTTP " + e.statusCode() + ": " + scrub(e.getMessage()), e);
        } catch (AnthropicException e) {
            obs.error(e);
            throw new LlmHttpException(0, "Anthropic SDK stream failed: " + scrub(e.getMessage()), e);
        } finally {
            obs.stop();
        }
    }

    // ------------------------------------------------------------------ tools

    /**
     * One model call with tools on offer, through the SDK's typed builders: {@code Tool}, {@code ToolChoice}, and messages made of
     * {@code tool_use} and {@code tool_result} blocks. Nothing is run here: the caller runs the tools.
     */
    public ToolReply sendTools(ToolMessagesRequest req) {
        Observation obs = Spans.model(registry, "sdk", model.get(), req.maxTokens(), null);
        Spans.prompt(obs, req.system(), com.aiengineering.plainllm.ToolWire.forTrace(req.turns()));
        try (Observation.Scope ignored = obs.openScope()) {
            Message m = client().messages().create(toolParams(req));
            StringBuilder text = new StringBuilder();
            List<ToolCall> calls = new ArrayList<>();
            for (var block : m.content()) {
                block.text().ifPresent(t -> text.append(t.text()));
                block.toolUse().ifPresent(use -> calls.add(new ToolCall(use.id(), use.name(), TOOL_JSON.writeValueAsString(use._input().convert(Object.class)))));
            }
            String stop = m.stopReason().map(r -> r.asString()).orElse("");
            Spans.modelDone(obs, m.usage().inputTokens(), m.usage().outputTokens(), stop);
            return new ToolReply(text.toString(), calls, m.usage().inputTokens(), m.usage().outputTokens(), stop);
        } catch (AnthropicServiceException e) {
            obs.error(e);
            throw new LlmHttpException(e.statusCode(), "Anthropic answered HTTP " + e.statusCode() + ": " + scrub(e.getMessage()), e);
        } catch (AnthropicException e) {
            obs.error(e);
            throw new LlmHttpException(0, "Anthropic SDK call failed: " + scrub(e.getMessage()), e);
        } catch (RuntimeException e) {   // a missing key, a request that could not be built: the trace must show the failure too
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    private static final tools.jackson.databind.json.JsonMapper TOOL_JSON = new tools.jackson.databind.json.JsonMapper();

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(String jsonText) {
        try {
            Object parsed = TOOL_JSON.readValue(jsonText == null || jsonText.isBlank() ? "{}" : jsonText, Object.class);
            return parsed instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
        } catch (RuntimeException notJson) {
            return Map.of();
        }
    }

    private MessageCreateParams toolParams(ToolMessagesRequest req) {
        MessageCreateParams.Builder b = MessageCreateParams.builder().model(model.get()).maxTokens(req.maxTokens());
        if (req.system() != null && !req.system().isBlank()) b.system(req.system());
        if (!req.tools().isEmpty()) {
            for (var spec : req.tools()) {
                var schema = Tool.InputSchema.builder();
                object(spec.inputSchema()).forEach((k, v) -> {
                    if (!"type".equals(k)) schema.putAdditionalProperty(k, JsonValue.from(v));   // the SDK sets type: object itself
                });
                b.addTool(Tool.builder().name(spec.name()).description(spec.description()).inputSchema(schema.build()).build());
            }
            boolean one = !req.parallel();
            switch (req.choice().mode()) {
                case "any" -> b.toolChoice(ToolChoiceAny.builder().disableParallelToolUse(one).build());
                case "tool" -> b.toolChoice(ToolChoiceTool.builder().name(req.choice().name()).disableParallelToolUse(one).build());
                case "none" -> b.toolChoice(ToolChoiceNone.builder().build());
                default -> b.toolChoice(ToolChoiceAuto.builder().disableParallelToolUse(one).build());
            }
        }
        for (ToolTurn turn : req.turns()) {
            switch (turn) {
                case ToolTurn.User u -> b.addUserMessage(u.text());
                case ToolTurn.Assistant a -> {
                    List<ContentBlockParam> blocks = new ArrayList<>();
                    if (a.text() != null && !a.text().isBlank()) blocks.add(ContentBlockParam.ofText(TextBlockParam.builder().text(a.text()).build()));
                    for (ToolCall c : a.calls()) {
                        var input = ToolUseBlockParam.Input.builder();
                        object(c.arguments()).forEach((k, v) -> input.putAdditionalProperty(k, JsonValue.from(v)));
                        blocks.add(ContentBlockParam.ofToolUse(ToolUseBlockParam.builder().id(c.id()).name(c.name()).input(input.build()).build()));
                    }
                    b.addMessage(MessageParam.ofAssistantOfContentBlockParams(blocks));
                }
                case ToolTurn.Results r -> {
                    List<ContentBlockParam> blocks = new ArrayList<>();
                    for (var result : r.results()) {
                        var block = ToolResultBlockParam.builder().toolUseId(result.callId()).content(result.content());
                        if (result.error()) block.isError(true);
                        blocks.add(ContentBlockParam.ofToolResult(block.build()));
                    }
                    b.addMessage(MessageParam.ofUserOfContentBlockParams(blocks));
                }
            }
        }
        return b.build();
    }

    private MessageCreateParams params(MessagesRequest req) {
        MessageCreateParams.Builder b = MessageCreateParams.builder().model(model.get()).maxTokens(req.maxTokens());
        if (req.system() != null && !req.system().isBlank()) b.system(req.system());
        for (Turn t : req.turns()) {
            if ("assistant".equals(t.role())) b.addAssistantMessage(t.content());
            else b.addUserMessage(t.content());
        }
        // The SDK has no typed setter for temperature in this version, so it goes in as an extra body property.
        if (req.temperature() != null) b.putAdditionalBodyProperty("temperature", JsonValue.from(req.temperature()));
        if (req.jsonSchema() != null) b.outputConfig(outputConfig(req.jsonSchema()));   // provider-native structured output
        if (req.cache()) b.cacheControl(com.anthropic.models.messages.CacheControlEphemeral.builder().build());   // automatic prompt caching
        return b.build();
    }

    /** The schema text as the SDK's typed {@code output_config.format}: the SDK sends {@code type: json_schema} itself. */
    @SuppressWarnings("unchecked")
    static OutputConfig outputConfig(String jsonSchema) {
        var schema = JsonOutputFormat.Schema.builder();
        new tools.jackson.databind.json.JsonMapper().readValue(jsonSchema, java.util.Map.class)
                .forEach((k, v) -> schema.putAdditionalProperty((String) k, JsonValue.from(v)));
        return OutputConfig.builder().format(JsonOutputFormat.builder().schema(schema.build()).build()).build();
    }

    private static String scrub(String s) {
        return s == null ? "" : KEY_LIKE.matcher(s).replaceAll("sk-***");
    }
}
