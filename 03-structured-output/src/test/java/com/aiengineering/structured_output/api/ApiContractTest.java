package com.aiengineering.structured_output.api;

import com.aiengineering.llm.api.EngineController;
import com.aiengineering.labguards.ApiExceptionHandler;
import com.aiengineering.structured_output.application.ActionItemService;
import com.aiengineering.structured_output.application.InvoiceService;
import com.aiengineering.structured_output.application.ParseService;
import com.aiengineering.structured_output.application.SchemaService;
import com.aiengineering.structured_output.application.StructuredLlms;
import com.aiengineering.structured_output.application.TriageService;
import com.aiengineering.structured_output.application.ValidatingExtractor;
import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.Category;
import com.aiengineering.structured_output.domain.model.Extracted;
import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.Priority;
import com.aiengineering.structured_output.domain.model.Triage;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.domain.model.Usage;
import com.aiengineering.structured_output.domain.port.StructuredLlm;
import com.aiengineering.structured_output.infrastructure.springai.BeanJsonCodec;
import com.aiengineering.structured_output.infrastructure.springai.BeanSchemaProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.containsString;

/** Every endpoint through Spring MVC. Real controllers, services, loop, converter and schema; only the model is a fake. */
class ApiContractTest {
    private static final String LEAKY = "upstream said: key sk-abcdef123456 is invalid";

    /** Answers from a queue of prepared values; throws when told to fail. */
    static class FakeLlm implements StructuredLlm {
        final List<Object> queue = new ArrayList<>();
        final List<String> users = new ArrayList<>();
        boolean fail;

        @SuppressWarnings("unchecked")
        private <R> Extracted<R> next(String user) {
            if (fail) throw new IllegalStateException(LEAKY);
            users.add(user);
            Object v = queue.remove(0);
            if (v instanceof RuntimeException e) throw e;
            return new Extracted<>((R) v, new Usage(120, 30));
        }
        @Override public <T> Extracted<T> one(String s, String u, Class<T> t) { return next(u); }
        @Override public <T> Extracted<List<T>> many(String s, String u, Class<T> t) { return next(u); }
    }

    private final com.aiengineering.plainllm.engine.EngineSwitch engines = new com.aiengineering.plainllm.engine.EngineSwitch(com.aiengineering.plainllm.engine.EngineSwitch.ALL, "springai");
    private MockMvc mvc;
    private FakeLlm llm;
    private FakeLlm nativeLlm;
    /** Streams whatever events the test queues. */
    private final java.util.concurrent.atomic.AtomicReference<List<com.aiengineering.structured_output.domain.model.StreamEvent>> streamed = new java.util.concurrent.atomic.AtomicReference<>(List.of());
    /** One scripted stream per attempt (taken in order); when none is queued, {@link #streamed} answers. The user messages each attempt received are kept. */
    private final java.util.Deque<List<com.aiengineering.structured_output.domain.model.StreamEvent>> attemptsQueue = new java.util.ArrayDeque<>();
    private final List<String> streamUsers = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final com.aiengineering.structured_output.domain.port.StructuredStream streamPort = (system, user, type, list) -> {
        streamUsers.add(user);
        var next = attemptsQueue.poll();
        return reactor.core.publisher.Flux.fromIterable(next != null ? next : streamed.get());
    };

    @BeforeEach
    void wire() {
        llm = new FakeLlm();
        nativeLlm = new FakeLlm();
        var llms = new StructuredLlms(llm, nativeLlm);
        var loop = new ValidatingExtractor();
        mvc = MockMvcBuilders.standaloneSetup(
                        new ExtractionController(new InvoiceService(llms, loop), new TriageService(llms, loop), new ActionItemService(llms, loop),
                                new com.aiengineering.structured_output.application.StreamingExtractionService(streamPort)),
                        new EngineController(engines),
                        new SchemaController(new SchemaService(new BeanSchemaProvider()), new ParseService(new BeanJsonCodec())))
                .setControllerAdvice(new ApiExceptionHandler()).build();
    }

    private static MockHttpServletRequestBuilder json(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static InvoiceData good() { return new InvoiceData("ACME", "INV-2041", new BigDecimal("50.00"), "USD", List.of("2 x Widget")); }

    @Test
    void extractReturnsTheTypedInvoiceTheAttemptsAndTheTokens() throws Exception {
        llm.queue.add(good());
        mvc.perform(json("/extract", "{\"text\":\"ACME invoice\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.value.vendor").value("ACME"))
                .andExpect(jsonPath("$.value.total").value(50.00))
                .andExpect(jsonPath("$.violations.length()").value(0))
                .andExpect(jsonPath("$.attempts.length()").value(1))
                .andExpect(jsonPath("$.usage.inputTokens").value(120))
                .andExpect(jsonPath("$.usage.outputTokens").value(30));
    }

    @Test
    void retryTrueFixesARuleFailureAndShowsBothAttempts() throws Exception {
        llm.queue.add(new InvoiceData("ACME", "INV-1", new BigDecimal("5"), null, List.of()));
        llm.queue.add(good());
        mvc.perform(json("/extract", "{\"text\":\"ACME invoice\",\"retry\":true}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.attempts.length()").value(2))
                .andExpect(jsonPath("$.attempts[0].violations[0]").value("currency is missing"))
                .andExpect(jsonPath("$.usage.inputTokens").value(240));
        assertThat(llm.users.get(1)).contains("- currency is missing");
    }

    @Test
    void withoutRetryARuleFailureIs200WithTheViolations() throws Exception {
        llm.queue.add(new InvoiceData("ACME", "INV-1", new BigDecimal("5"), "usd", List.of()));
        mvc.perform(json("/extract", "{\"text\":\"x\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.violations[0]").value("currency must be a 3-letter ISO code such as USD"));
        assertThat(llm.users).hasSize(1);
    }

    @Test
    void anUnparseableReplyIs200AndInvalidNotA500() throws Exception {
        llm.queue.add(new UnparseableOutput("Unexpected character"));
        mvc.perform(json("/extract", "{\"text\":\"x\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.value").doesNotExist())
                .andExpect(jsonPath("$.attempts[0].error").value("Unexpected character"));
    }

    @Test
    void triageReturnsEnumsAsNames() throws Exception {
        llm.queue.add(new Triage(Category.TECHNICAL, Priority.MEDIUM, "App crashes on settings."));
        mvc.perform(json("/triage", "{\"message\":\"The app crashes\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.value.category").value("TECHNICAL"))
                .andExpect(jsonPath("$.value.priority").value("MEDIUM"))
                .andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void actionsReturnsAListAndNullsStayNull() throws Exception {
        llm.queue.add(List.of(new ActionItem("Asha", "Send the deck", "Friday"), new ActionItem(null, "Book a room", null)));
        mvc.perform(json("/actions", "{\"notes\":\"notes\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.value.length()").value(2))
                .andExpect(jsonPath("$.value[0].owner").value("Asha"))
                .andExpect(jsonPath("$.value[1].owner").doesNotExist())
                .andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void schemasAreFreeAndComeFromTheRealConverter() throws Exception {
        mvc.perform(get("/schemas")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].name").value("InvoiceData"))
                .andExpect(jsonPath("$[0].jsonSchema").value(containsString("invoiceNumber")))
                .andExpect(jsonPath("$[0].approxTokens").value(org.hamcrest.Matchers.greaterThan(20)))
                .andExpect(jsonPath("$[1].jsonSchema").value(containsString("BILLING")));
        assertThat(llm.users).isEmpty();
    }

    @Test
    void theParseLabAcceptsAFencedReplyAndExplainsABadOne() throws Exception {
        String fenced = "```json\\n{\\\"vendor\\\":\\\"ACME\\\",\\\"invoiceNumber\\\":\\\"1\\\",\\\"total\\\":9.5,\\\"currency\\\":\\\"USD\\\"}\\n```";
        mvc.perform(json("/parse", "{\"text\":\"" + fenced + "\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.fencesRemoved").value(true))
                .andExpect(jsonPath("$.invoice.vendor").value("ACME")).andExpect(jsonPath("$.violations.length()").value(0));
        mvc.perform(json("/parse", "{\"text\":\"Sure! Here is the invoice.\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false)).andExpect(jsonPath("$.error").isString()).andExpect(jsonPath("$.invoice").doesNotExist());
        mvc.perform(json("/parse", "{\"text\":\"{\\\"vendor\\\":\\\"ACME\\\"}\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.violations.length()").value(3));
    }


    @Test
    void badInputIs400AndNeverReachesTheModel() throws Exception {
        for (String[] c : new String[][]{{"/extract", "{\"text\":\"\"}"}, {"/extract", "{}"}, {"/triage", "{\"message\":\" \"}"}, {"/actions", "{}"}, {"/parse", "{}"}}) {
            mvc.perform(json(c[0], c[1])).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").isString());
        }
        assertThat(llm.users).isEmpty();
    }

    @Test
    void malformedRequestJsonIs400() throws Exception {
        mvc.perform(json("/extract", "{bad")).andExpect(status().isBadRequest());
    }

    @Test
    void anUpstreamFailureIs502WithAMaskedMessage() throws Exception {
        llm.fail = true;
        for (String[] c : new String[][]{{"/extract", "{\"text\":\"x\"}"}, {"/triage", "{\"message\":\"x\"}"}, {"/actions", "{\"notes\":\"x\"}"}}) {
            String body = mvc.perform(json(c[0], c[1])).andExpect(status().isBadGateway()).andExpect(jsonPath("$.error").isString())
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain("sk-abcdef123456");
        }
    }

    @Test
    void engineCanBeReadAndSwitchedAtRuntime() throws Exception {
        mvc.perform(get("/engine")).andExpect(status().isOk()).andExpect(jsonPath("$.engine").value("springai"))
                .andExpect(jsonPath("$.available[0]").value("springai")).andExpect(jsonPath("$.available[1]").value("plain")).andExpect(jsonPath("$.available[2]").value("sdk"));
        mvc.perform(post("/engine").contentType("application/json").content("{\"engine\":\"sdk\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.engine").value("sdk"))
                .andExpect(jsonPath("$.description").value(containsString("official Java SDKs")));
        mvc.perform(get("/engine")).andExpect(jsonPath("$.engine").value("sdk"));
    }

    @Test
    void anUnknownEngineIs400AndKeepsTheCurrentOne() throws Exception {
        mvc.perform(post("/engine").contentType("application/json").content("{\"engine\":\"gpt\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("springai, plain, sdk")));
        mvc.perform(post("/engine").contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        mvc.perform(get("/engine")).andExpect(jsonPath("$.engine").value("springai"));
    }

    // ------------------------------------------------------------------ provider-native mode

    @Test
    void theDefaultModeIsPromptAndNativeIsChosenPerRequest() throws Exception {
        llm.queue.add(good());
        mvc.perform(json("/extract", "{\"text\":\"Invoice\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("prompt"));
        nativeLlm.queue.add(good());
        mvc.perform(json("/extract", "{\"text\":\"Invoice\",\"mode\":\"native\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("native")).andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.value.vendor").value("ACME"));
        assertThat(llm.users).hasSize(1);
        assertThat(nativeLlm.users).hasSize(1);
    }

    @Test
    void nativeModeWorksForEveryUseCase() throws Exception {
        nativeLlm.queue.add(new Triage(Category.BILLING, Priority.HIGH, "Charged twice."));
        mvc.perform(json("/triage", "{\"message\":\"I was charged twice\",\"mode\":\"NATIVE\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("native")).andExpect(jsonPath("$.value.category").value("BILLING"));
        nativeLlm.queue.add(List.of(new ActionItem("Ann", "send report", "Friday")));
        mvc.perform(json("/actions", "{\"notes\":\"Ann sends the report Friday\",\"mode\":\"native\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("native")).andExpect(jsonPath("$.value[0].owner").value("Ann"));
    }

    @Test
    void aWrongModeIsA400NotASilentDefault() throws Exception {
        mvc.perform(json("/extract", "{\"text\":\"Invoice\",\"mode\":\"nativ\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("mode must be")));
        assertThat(llm.users).isEmpty();
        assertThat(nativeLlm.users).isEmpty();
    }

    @Test
    void schemasShowBothFormsOfEveryType() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/schemas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].nativeSchema").value(org.hamcrest.Matchers.containsString("\"additionalProperties\":false")))
                .andExpect(jsonPath("$[0].jsonSchema").exists())
                .andExpect(jsonPath("$[1].nativeSchema").value(org.hamcrest.Matchers.containsString("\"enum\"")));
    }

    // ------------------------------------------------------------------ streamed extraction (server-sent events)

    private String sse(String url, String body) throws Exception {
        var started = mvc.perform(json(url, body)).andExpect(request().asyncStarted()).andReturn();
        return mvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void extractStreamSendsDeltasThenTheValidatedResult() throws Exception {
        var ok = new InvoiceData("ACME", "INV-1", new BigDecimal("50.00"), "USD", List.of());
        streamed.set(List.of(new com.aiengineering.structured_output.domain.model.StreamEvent.Delta("{\"vendor\":"),
                new com.aiengineering.structured_output.domain.model.StreamEvent.Delta("\"ACME\"}"),
                new com.aiengineering.structured_output.domain.model.StreamEvent.Parsed(ok, new Usage(500, 40))));
        String body = sse("/extract/stream", "{\"text\":\"Invoice\"}");
        assertThat(body).contains("event:delta").contains("\"text\":\"{\\\"vendor\\\":\"").contains("event:result")
                .contains("\"valid\":true").contains("\"vendor\":\"ACME\"").contains("\"inputTokens\":500");
        assertThat(body.indexOf("event:delta")).isLessThan(body.indexOf("event:result"));
    }

    @Test
    void aStreamedValueThatBreaksARuleIsStillAResultWithTheViolations() throws Exception {
        var noCurrency = new InvoiceData("ACME", "INV-1", new BigDecimal("50.00"), null, List.of());
        streamed.set(List.of(new com.aiengineering.structured_output.domain.model.StreamEvent.Parsed(noCurrency, new Usage(1, 1))));
        String body = sse("/extract/stream", "{\"text\":\"Invoice\"}");
        assertThat(body).contains("event:result").contains("\"valid\":false").contains("currency");
    }

    @Test
    void triageAndActionsStreamToo() throws Exception {
        streamed.set(List.of(new com.aiengineering.structured_output.domain.model.StreamEvent.Parsed(new Triage(Category.BILLING, Priority.HIGH, "Charged twice."), new Usage(1, 1))));
        assertThat(sse("/triage/stream", "{\"message\":\"charged twice\"}")).contains("event:result").contains("BILLING");
        streamed.set(List.of(new com.aiengineering.structured_output.domain.model.StreamEvent.Parsed(List.of(new ActionItem("Ann", "send", null)), new Usage(1, 1))));
        assertThat(sse("/actions/stream", "{\"notes\":\"Ann sends it\"}")).contains("event:result").contains("\"owner\":\"Ann\"");
    }

    @Test
    void aProblemEventCarriesTheMessageAndABadRequestIsAPlain400() throws Exception {
        streamed.set(List.of(new com.aiengineering.structured_output.domain.model.StreamEvent.Problem("the model stopped with 'refusal'")));
        assertThat(sse("/extract/stream", "{\"text\":\"Invoice\"}")).contains("event:problem").contains("refusal");
        mvc.perform(json("/extract/stream", "{\"text\":\" \"}")).andExpect(status().isBadRequest());
    }

    // ---- retry on a stream

    private static com.aiengineering.structured_output.domain.model.StreamEvent.Parsed parsed(InvoiceData v, int in, int out) {
        return new com.aiengineering.structured_output.domain.model.StreamEvent.Parsed(v, new Usage(in, out));
    }

    @Test
    void aStreamedRuleFailureIsRetriedOnceWhenAskedAndTheProblemsAreNamedToTheModel() throws Exception {
        var noCurrency = new InvoiceData("ACME", "INV-1", new BigDecimal("50.00"), null, List.of());
        var fixed = new InvoiceData("ACME", "INV-1", new BigDecimal("50.00"), "USD", List.of());
        attemptsQueue.add(List.of(new com.aiengineering.structured_output.domain.model.StreamEvent.Delta("{first}"), parsed(noCurrency, 100, 10)));
        attemptsQueue.add(List.of(new com.aiengineering.structured_output.domain.model.StreamEvent.Delta("{second}"), parsed(fixed, 120, 12)));
        String body = sse("/extract/stream", "{\"text\":\"Invoice\",\"retry\":true}");
        assertThat(body).contains("event:retry").contains("currency").contains("event:result").contains("\"valid\":true").contains("\"attempts\":2");
        assertThat(body.indexOf("{first}")).isLessThan(body.indexOf("event:retry"));
        assertThat(body.indexOf("event:retry")).as("the second attempt's text comes after the retry marker").isLessThan(body.indexOf("{second}"));
        assertThat(body).as("usage in the result is the sum of both attempts").contains("\"inputTokens\":220").contains("\"outputTokens\":22");
        assertThat(streamUsers).hasSize(2);
        assertThat(streamUsers.get(1)).contains("Invoice").contains("rejected").contains("currency");
    }

    @Test
    void withoutTheRetryFlagAStreamedRuleFailureIsReportedAndNothingIsAskedAgain() throws Exception {
        var noCurrency = new InvoiceData("ACME", "INV-1", new BigDecimal("50.00"), null, List.of());
        attemptsQueue.add(List.of(parsed(noCurrency, 1, 1)));
        String body = sse("/extract/stream", "{\"text\":\"Invoice\"}");
        assertThat(body).doesNotContain("event:retry").contains("\"valid\":false").contains("\"attempts\":1");
        assertThat(streamUsers).hasSize(1);
    }

    @Test
    void aStreamedRetryStopsAfterTwoAttemptsEvenIfTheSecondIsStillWrong() throws Exception {
        var noCurrency = new InvoiceData("ACME", "INV-1", new BigDecimal("50.00"), null, List.of());
        attemptsQueue.add(List.of(parsed(noCurrency, 1, 1)));
        attemptsQueue.add(List.of(parsed(noCurrency, 1, 1)));
        attemptsQueue.add(List.of(parsed(noCurrency, 1, 1)));   // must never be consumed
        String body = sse("/extract/stream", "{\"text\":\"Invoice\",\"retry\":true}");
        assertThat(body.split("event:retry", -1).length - 1).isEqualTo(1);
        assertThat(body).contains("\"valid\":false").contains("\"attempts\":2");
        assertThat(streamUsers).hasSize(2);
        assertThat(attemptsQueue).hasSize(1);
    }

    @Test
    void aProblemOnTheFirstStreamIsNeverRetried() throws Exception {
        attemptsQueue.add(List.of(new com.aiengineering.structured_output.domain.model.StreamEvent.Problem("the model stopped with 'refusal'")));
        attemptsQueue.add(List.of(parsed(new InvoiceData("A", "1", BigDecimal.ONE, "USD", List.of()), 1, 1)));
        String body = sse("/extract/stream", "{\"text\":\"Invoice\",\"retry\":true}");
        assertThat(body).contains("event:problem").doesNotContain("event:retry").doesNotContain("event:result");
        assertThat(streamUsers).hasSize(1);
    }
}
