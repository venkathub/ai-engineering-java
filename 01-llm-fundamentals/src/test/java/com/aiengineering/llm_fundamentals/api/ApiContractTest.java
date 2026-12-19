package com.aiengineering.llm_fundamentals.api;

import com.aiengineering.labguards.ApiExceptionHandler;
import com.aiengineering.llm_fundamentals.application.ChatService;
import com.aiengineering.llm_fundamentals.application.ConversationService;
import com.aiengineering.llm_fundamentals.application.ModelService;
import com.aiengineering.llm_fundamentals.application.ProviderComparisonService;
import com.aiengineering.llm_fundamentals.application.ProviderRegistry;
import com.aiengineering.llm_fundamentals.application.SamplingService;
import com.aiengineering.llm_fundamentals.application.TokenService;
import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.model.ChatRequest;
import com.aiengineering.llm_fundamentals.domain.model.Completion;
import com.aiengineering.llm_fundamentals.domain.model.ModelEntry;
import com.aiengineering.llm_fundamentals.domain.model.ModelInfo;
import com.aiengineering.llm_fundamentals.domain.model.ProbeResult;
import com.aiengineering.llm_fundamentals.domain.model.StreamChunk;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.domain.port.LlmChat;
import com.aiengineering.llm_fundamentals.domain.port.ModelCatalog;
import com.aiengineering.llm_fundamentals.domain.port.SamplingGateway;
import com.aiengineering.llm_fundamentals.domain.port.TokenCounter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import reactor.core.publisher.Flux;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The HTTP contract, checked for real: URL, parameters, status codes and JSON shapes, through Spring MVC with the controllers and the
 * error handler, backed by fake ports. No API key, no network, no cost. The page and the Bruno collection rely on exactly these shapes.
 */
class ApiContractTest {
    private static final String LEAKY = "upstream said: key sk-abcdef123456 is invalid";

    static class FakeLlm implements LlmChat {
        boolean fail;
        @Override public ChatOutcome complete(ChatRequest r) {
            if (fail) throw new IllegalStateException(LEAKY);
            return new ChatOutcome("fake answer", 7L, 3L, "end_turn");
        }
        @Override public Flux<StreamChunk> stream(String system, String text) { return Flux.just(new StreamChunk.Text("Hel"), new StreamChunk.Text("lo"), new StreamChunk.Usage(36, 2)); }
        @Override public String activeProvider() { return "Fake"; }
    }

    static class FakeAnthropic implements ModelCatalog, TokenCounter, SamplingGateway {
        boolean fail;
        @Override public String configuredModel() { return "claude-test"; }
        @Override public int configuredMaxTokens() { return 4096; }
        @Override public ModelInfo info() { return new ModelInfo("Claude Test", 1_000_000L, 128_000L, null); }
        @Override public List<ModelEntry> list() { return List.of(new ModelEntry("claude-test", "Claude Test"), new ModelEntry("claude-old", "Claude Old")); }
        @Override public long count(String system, String text) { if (fail) throw new IllegalStateException(LEAKY); return 20; }
        @Override public List<ProbeResult> probe(String model) { return List.of(new ProbeResult("temperature", "0.5", false, "deprecated"), new ProbeResult("top_p", "0.5", true, "accepted")); }
        @Override public Completion sample(String model, String prompt, Double t, Double p, int max) { return new Completion(model, t, p, "RoboBrews", 10L, 3L, "end_turn", 42); }
    }

    record Provider(String id, boolean fails) implements ChatProvider {
        @Override public String displayName() { return id; }
        @Override public String model() { return "m-" + id; }
        @Override public ChatOutcome call(String prompt) {
            if (fails) throw new IllegalStateException(LEAKY);
            return new ChatOutcome("hi from " + id, 5L, 2L, "stop");
        }
        @Override public ChatOutcome call(String prompt, Double temperature, Double topP) { return call(prompt); }
        @Override public Flux<StreamChunk> stream(String prompt) { return Flux.just(new StreamChunk.Text("hi from " + id), new StreamChunk.Usage(5, 2)); }
    }

    private final com.aiengineering.plainllm.engine.EngineSwitch engines = new com.aiengineering.plainllm.engine.EngineSwitch(com.aiengineering.plainllm.engine.EngineSwitch.ALL, "springai");
    private MockMvc mvc;
    private FakeLlm llm;
    private FakeAnthropic anthropic;

    @BeforeEach
    void wire() {
        llm = new FakeLlm();
        anthropic = new FakeAnthropic();
        var registry = new ProviderRegistry(List.of(new Provider("claude", false), new Provider("openai", true)));
        mvc = MockMvcBuilders.standaloneSetup(
                        new ChatController(new ChatService(llm)),
                        new ModelController(new ModelService(anthropic, llm)),
                        new TokenController(new TokenService(llm, anthropic)),
                        new SamplingController(new SamplingService(llm, anthropic, anthropic, registry)),
                        new ConversationController(new ConversationService(llm), new ProviderComparisonService(registry)),
                        new EngineController(engines))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    // ------------------------------------------------------------------ chat
    @Test
    void chatReturnsPlainText() throws Exception {
        mvc.perform(get("/chat").param("q", "hi")).andExpect(status().isOk()).andExpect(content().string("fake answer"));
    }

    @Test
    void chatWithoutAQuestionIs400() throws Exception {
        mvc.perform(get("/chat")).andExpect(status().isBadRequest());
        mvc.perform(get("/chat").param("q", "  ")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").isString());
    }

    @Test
    void aProviderCanBeStreamedByIdAndAnUnknownOneIs400() throws Exception {
        MvcResult started = mvc.perform(get("/lab/provider-stream").param("q", "hi").param("provider", "openai")).andExpect(request().asyncStarted()).andReturn();
        started.getAsyncResult();
        String body = mvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(body).contains("hi from openai").contains("event:usage").contains("{\"in\":5,\"out\":2}");
        mvc.perform(get("/lab/provider-stream").param("q", "hi").param("provider", "nope")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("claude")));
    }

    @Test
    void streamSendsTextEventsThenAUsageEvent() throws Exception {
        MvcResult started = mvc.perform(get("/chat/stream").param("q", "hi")).andExpect(request().asyncStarted()).andReturn();
        started.getAsyncResult();
        String body = mvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        // Parse it the way a browser does (SSE spec: drop exactly one space after "data:").
        List<String> texts = new java.util.ArrayList<>();
        String usage = null;
        for (String ev : body.split("\n\n")) {
            String name = "message";
            StringBuilder data = new StringBuilder();
            for (String line : ev.split("\n")) {
                if (line.startsWith("event:")) name = line.substring(6).trim();
                else if (line.startsWith("data:")) data.append(line.substring(line.length() > 5 && line.charAt(5) == ' ' ? 6 : 5));
            }
            if (name.equals("usage")) usage = data.toString(); else if (data.length() > 0) texts.add(data.toString());
        }
        assertEquals(List.of("Hel", "lo"), texts, body);
        assertEquals("{\"in\":36,\"out\":2}", usage, body);
        assertTrue(body.indexOf("event:usage") > body.lastIndexOf("lo"), "usage is the last event");
    }

    // ------------------------------------------------------------------ model and limits
    @Test
    void modelShowsProviderModelAndLimits() throws Exception {
        mvc.perform(get("/lab/model")).andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("Fake"))
                .andExpect(jsonPath("$.model").value("claude-test"))
                .andExpect(jsonPath("$.configuredMaxTokens").value(4096))
                .andExpect(jsonPath("$.maxInputTokens").value(1_000_000))
                .andExpect(jsonPath("$.maxOutputTokens").value(128_000));
    }

    @Test
    void modelsListsEntriesAndTheConfiguredOne() throws Exception {
        mvc.perform(get("/lab/models")).andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value("claude-test"))
                .andExpect(jsonPath("$.models.length()").value(2))
                .andExpect(jsonPath("$.models[0].id").value("claude-test"));
    }

    // ------------------------------------------------------------------ tokens
    @Test
    void usageReportsTokens() throws Exception {
        mvc.perform(get("/lab/usage").param("q", "hi")).andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("fake answer"))
                .andExpect(jsonPath("$.promptTokens").value(7))
                .andExpect(jsonPath("$.completionTokens").value(3));
    }

    @Test
    void countReturnsInputTokensAndCharacters() throws Exception {
        mvc.perform(post("/lab/count").contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"hello\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.inputTokens").value(20)).andExpect(jsonPath("$.characters").value(5));
    }

    @Test
    void emptyTextCountsAsZeroWithoutAskingTheProviderAndMalformedJsonIs400() throws Exception {
        mvc.perform(post("/lab/count").contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.inputTokens").value(0));
        mvc.perform(post("/lab/count").contentType(MediaType.APPLICATION_JSON).content("{nope")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("The request body is not valid JSON for this endpoint."));
    }

    // ------------------------------------------------------------------ sampling
    @Test
    void probeListsEachParameter() throws Exception {
        mvc.perform(get("/lab/sampling-probe").param("model", "claude-old")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].param").value("temperature")).andExpect(jsonPath("$[0].accepted").value(false))
                .andExpect(jsonPath("$[1].accepted").value(true));
    }

    @Test
    void probeRejectsAnOddModelId() throws Exception {
        mvc.perform(get("/lab/sampling-probe").param("model", "bad id!")).andExpect(status().isBadRequest());
    }

    @Test
    void claudeSamplingReturnsACompletionAndValidatesTemperature() throws Exception {
        mvc.perform(get("/lab/claude-sampling").param("q", "name").param("model", "claude-old").param("temperature", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.answer").value("RoboBrews")).andExpect(jsonPath("$.model").value("claude-old"))
                .andExpect(jsonPath("$.temperature").value(1.0)).andExpect(jsonPath("$.ms").value(42));
        mvc.perform(get("/lab/claude-sampling").param("q", "name").param("temperature", "1.5"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("0 to 1")));
    }

    @Test
    void openAiSamplingNeedsATemperatureAndChecksItsRange() throws Exception {
        mvc.perform(get("/lab/openai-sampling").param("q", "x")).andExpect(status().isBadRequest());
        mvc.perform(get("/lab/openai-sampling").param("q", "x").param("temperature", "5")).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ conversation
    @Test
    void conversationReturnsTheAnswerAndTheCapUsed() throws Exception {
        String body = "{\"system\":\"rules\",\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}],\"maxTokens\":50}";
        mvc.perform(post("/lab/chat").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("fake answer")).andExpect(jsonPath("$.finishReason").value("end_turn"))
                .andExpect(jsonPath("$.maxTokensUsed").value(50));
    }

    @Test
    void conversationRejectsALastMessageFromTheAssistantAndBadJson() throws Exception {
        String bad = "{\"messages\":[{\"role\":\"assistant\",\"content\":\"hi\"}]}";
        mvc.perform(post("/lab/chat").contentType(MediaType.APPLICATION_JSON).content(bad)).andExpect(status().isBadRequest());
        mvc.perform(post("/lab/chat").contentType(MediaType.APPLICATION_JSON).content("not json")).andExpect(status().isBadRequest());
    }

    @Test
    void providersReportsEachOneAndAFailingOneDoesNotBreakTheResponse() throws Exception {
        String body = mvc.perform(get("/lab/providers").param("q", "hi")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].ok").value(true)).andExpect(jsonPath("$[0].answer").value("hi from claude"))
                .andExpect(jsonPath("$[1].ok").value(false)).andReturn().getResponse().getContentAsString();
        assertFalse(body.contains("sk-abcdef123456"), "a provider's echoed key must never reach the browser");
    }

    // ------------------------------------------------------------------ failures
    @Test
    void anUpstreamFailureIs502WithAMaskedMessage() throws Exception {
        llm.fail = true;
        String body = mvc.perform(get("/chat").param("q", "hi")).andExpect(status().isBadGateway()).andExpect(jsonPath("$.error").isString())
                .andReturn().getResponse().getContentAsString();
        assertFalse(body.contains("sk-abcdef123456"), body);
        anthropic.fail = true;
        body = mvc.perform(post("/lab/count").contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"x\"}")).andExpect(status().isBadGateway())
                .andReturn().getResponse().getContentAsString();
        assertFalse(body.contains("sk-abcdef123456"), body);
    }

    @Test
    void configShowsTheConfiguredOutputCap() throws Exception {
        mvc.perform(get("/lab/config")).andExpect(status().isOk()).andExpect(jsonPath("$.maxTokens").value(4096));
    }

    @Test
    void springAiTemperatureDemoRunsTheSamePromptAtZeroAndOneAndValidatesInput() throws Exception {
        mvc.perform(get("/lab/temperature").param("q", "name"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['temperature=0.0']").value("fake answer"))
                .andExpect(jsonPath("$['temperature=1.0']").value("fake answer"));
        mvc.perform(get("/lab/temperature").param("q", "  ")).andExpect(status().isBadRequest());
    }

    @Test
    void unknownPathsAre404() throws Exception {
        mvc.perform(get("/lab/nope")).andExpect(status().isNotFound());
    }

    @Test
    void engineCanBeReadAndSwitchedAtRuntime() throws Exception {
        mvc.perform(get("/lab/engine")).andExpect(status().isOk()).andExpect(jsonPath("$.engine").value("springai"))
                .andExpect(jsonPath("$.available[0]").value("springai")).andExpect(jsonPath("$.available[1]").value("plain")).andExpect(jsonPath("$.available[2]").value("sdk"));
        mvc.perform(post("/lab/engine").contentType("application/json").content("{\"engine\":\"sdk\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.engine").value("sdk"))
                .andExpect(jsonPath("$.description").value(org.hamcrest.Matchers.containsString("official Java SDKs")));
        mvc.perform(get("/lab/engine")).andExpect(jsonPath("$.engine").value("sdk"));
    }

    @Test
    void anUnknownEngineIs400AndKeepsTheCurrentOne() throws Exception {
        mvc.perform(post("/lab/engine").contentType("application/json").content("{\"engine\":\"gpt\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("springai, plain, sdk")));
        mvc.perform(post("/lab/engine").contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        mvc.perform(get("/lab/engine")).andExpect(jsonPath("$.engine").value("springai"));
    }
}
