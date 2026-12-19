package com.aiengineering.structured_output.api;

import com.aiengineering.llm.api.EngineController;
import com.aiengineering.labguards.ApiExceptionHandler;
import com.aiengineering.structured_output.application.ActionItemService;
import com.aiengineering.structured_output.application.InvoiceService;
import com.aiengineering.structured_output.application.ParseService;
import com.aiengineering.structured_output.application.SchemaService;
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

    @BeforeEach
    void wire() {
        llm = new FakeLlm();
        var loop = new ValidatingExtractor();
        mvc = MockMvcBuilders.standaloneSetup(
                        new ExtractionController(new InvoiceService(llm, loop), new TriageService(llm, loop), new ActionItemService(llm, loop)),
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
}
