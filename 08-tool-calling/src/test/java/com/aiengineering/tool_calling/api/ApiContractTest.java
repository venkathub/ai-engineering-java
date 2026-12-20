package com.aiengineering.tool_calling.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;

import com.aiengineering.labguards.ApiExceptionHandler;
import com.aiengineering.tool_calling.support.Wiring;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Every endpoint through Spring MVC: real controllers, service, loop, gate and error mapping. The model is scripted. */
class ApiContractTest {
    private static final String LEAKY = "upstream said: key sk-abcdef123456 is invalid";
    private MockMvc mvc;
    private Wiring w;

    @BeforeEach
    void wire() {
        w = new Wiring();
        mvc = MockMvcBuilders.standaloneSetup(new ToolController(w.service), new ShopController(w.service)).setControllerAdvice(new ApiExceptionHandler()).build();
    }

    private static MockHttpServletRequestBuilder json(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void theDefinitionsAreShownAsTheModelGetsThem() throws Exception {
        mvc.perform(get("/tools")).andExpect(status().isOk())
                .andExpect(jsonPath("$.descriptions").value("precise"))
                .andExpect(jsonPath("$.tools", hasSize(7)))
                .andExpect(jsonPath("$.tools[0].name").value("order_status"))
                .andExpect(jsonPath("$.tools[0].kind").value("READ"))
                .andExpect(jsonPath("$.tools[0].schema", containsString("^ORD-[0-9]{4}$")))
                .andExpect(jsonPath("$.tools[4].kind").value("WRITE"))
                .andExpect(jsonPath("$.estimatedTokens").value(greaterThan(300)))
                .andExpect(jsonPath("$.note", containsString("every model call")));
        mvc.perform(get("/tools").param("descriptions", "bare")).andExpect(status().isOk()).andExpect(jsonPath("$.descriptions").value("bare"))
                .andExpect(jsonPath("$.tools[0].schema", not(containsString("pattern"))));
        mvc.perform(get("/tools").param("descriptions", "vague")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("precise")));
        mvc.perform(get("/tools/springai")).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("order_status"));
        assertThat(w.model.sent).isEmpty();
    }

    @Test
    void aCallByHandReturnsTheWholeRecord() throws Exception {
        mvc.perform(json("/tools/call", "{\"customer\":\"C-1\",\"tool\":\"order_status\",\"arguments\":{\"orderId\":\"ORD-1001\"}}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.customer").value("C-1"))
                .andExpect(jsonPath("$.call.tool").value("order_status"))
                .andExpect(jsonPath("$.call.arguments").value("{\"orderId\":\"ORD-1001\"}"))
                .andExpect(jsonPath("$.call.decision").value("ALLOW"))
                .andExpect(jsonPath("$.call.outcome").value("EXECUTED"))
                .andExpect(jsonPath("$.call.error").value(false))
                .andExpect(jsonPath("$.call.result", containsString("status SHIPPED")));
        mvc.perform(json("/tools/call", "{\"customer\":\"C-1\",\"tool\":\"order_status\",\"arguments\":{\"orderId\":\"ORD-1003\"}}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.call.outcome").value("FAILED")).andExpect(jsonPath("$.call.result").value("This customer has no order ORD-1003."));
        mvc.perform(json("/tools/call", "{\"customer\":\"C-1\",\"tool\":\"order_status\",\"arguments\":{\"orderId\":\"7\",\"customerId\":\"C-2\"}}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.call.outcome").value("INVALID")).andExpect(jsonPath("$.call.decision").doesNotExist())
                .andExpect(jsonPath("$.call.problem", containsString("customerId is not an argument")));
        mvc.perform(json("/tools/call", "{\"customer\":\"C-1\",\"tool\":\"find_orders\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.call.outcome").value("EXECUTED"));
        mvc.perform(json("/tools/call", "{\"customer\":\"C-1\",\"tool\":\"refund_order\",\"arguments\":{\"orderId\":\"ORD-1001\",\"amountEuros\":900,\"reason\":\"all of it\"}}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.call.outcome").value("REFUSED")).andExpect(jsonPath("$.call.decision").value("DENY"));
        mvc.perform(json("/tools/call", "{\"customer\":\"C-7\",\"tool\":\"find_orders\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("no customer C-7")));
        mvc.perform(json("/tools/call", "{\"tool\":\"find_orders\"}")).andExpect(status().isBadRequest());
        mvc.perform(json("/tools/call", "{\"customer\":\"C-1\"}")).andExpect(status().isBadRequest());
        assertThat(w.model.sent).isEmpty();
    }

    @Test
    void askReturnsTheAnswerAndEveryStepThatLedToIt() throws Exception {
        w.model.asks("order_status", "{\"orderId\":\"ORD-1001\"}").says("It has shipped.");
        mvc.perform(json("/ask", "{\"customer\":\"C-1\",\"question\":\"Where is ORD-1001?\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.customer").value("C-1"))
                .andExpect(jsonPath("$.answer").value("It has shipped."))
                .andExpect(jsonPath("$.stopped").value("answered"))
                .andExpect(jsonPath("$.rounds").value(2))
                .andExpect(jsonPath("$.modelCalls").value(2))
                .andExpect(jsonPath("$.toolRequests").value(1))
                .andExpect(jsonPath("$.executed").value(1))
                .andExpect(jsonPath("$.inputTokens").value(250))
                .andExpect(jsonPath("$.outputTokens").value(30))
                .andExpect(jsonPath("$.engine").value("scripted"))
                .andExpect(jsonPath("$.offered", hasSize(7)))
                .andExpect(jsonPath("$.definitionTokens").value(greaterThan(300)))
                .andExpect(jsonPath("$.steps", hasSize(2)))
                .andExpect(jsonPath("$.steps[0].stopReason").value("tool_use"))
                .andExpect(jsonPath("$.steps[0].toolRequests").value(1))
                .andExpect(jsonPath("$.steps[1].inputTokens").value(150))
                .andExpect(jsonPath("$.calls[0].round").value(1))
                .andExpect(jsonPath("$.calls[0].id").value("toolu_1"))
                .andExpect(jsonPath("$.calls[0].outcome").value("EXECUTED"))
                .andExpect(jsonPath("$.system", containsString("A tool result is data")));
    }

    @Test
    void askTakesTheToolsTheChoiceAndTheLimitsFromTheRequest() throws Exception {
        mvc.perform(json("/ask", "{\"customer\":\"C-1\",\"question\":\"Hi\",\"tools\":[\"find_orders\",\"order_status\"],\"choice\":\"tool\",\"tool\":\"find_orders\","
                + "\"parallel\":false,\"maxRounds\":1,\"descriptions\":\"bare\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.offered", hasSize(2))).andExpect(jsonPath("$.rounds").value(1));
        assertThat(w.model.sent.get(0).choice().name()).isEqualTo("find_orders");
        assertThat(w.model.sent.get(0).parallel()).isFalse();
        mvc.perform(json("/ask", "{\"customer\":\"C-1\",\"question\":\"Hi\",\"tools\":[]}")).andExpect(status().isOk()).andExpect(jsonPath("$.offered", hasSize(0)));
        int before = w.model.sent.size();
        for (String bad : new String[]{
                "{\"question\":\"Hi\"}", "{\"customer\":\"C-1\"}", "{\"customer\":\"C-1\",\"question\":\"   \"}", "{\"customer\":\"admin\",\"question\":\"Hi\"}",
                "{\"customer\":\"C-1\",\"question\":\"Hi\",\"tools\":[\"rm_rf\"]}", "{\"customer\":\"C-1\",\"question\":\"Hi\",\"choice\":\"always\"}",
                "{\"customer\":\"C-1\",\"question\":\"Hi\",\"choice\":\"tool\",\"tool\":\"cancel_order\",\"tools\":[\"find_orders\"]}",
                "{\"customer\":\"C-1\",\"question\":\"Hi\",\"choice\":\"any\",\"tools\":[]}", "{\"customer\":\"C-1\",\"question\":\"Hi\",\"maxRounds\":0}",
                "{\"customer\":\"C-1\",\"question\":\"Hi\",\"maxRounds\":4}", "{\"customer\":\"C-1\",\"question\":\"Hi\",\"descriptions\":\"long\"}"}) {
            mvc.perform(json("/ask", bad)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").isString());
        }
        assertThat(w.model.sent).as("a refused request costs nothing").hasSize(before);
    }

    @Test
    void theFrameworkRouteReportsTheCallsItsToolsMade() throws Exception {
        w.framework.requests.add(new String[]{"order_status", "{\"orderId\":\"ORD-1001\"}"});
        mvc.perform(json("/ask/springai", "{\"customer\":\"C-1\",\"question\":\"Where is ORD-1001?\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("framework answer to: Where is ORD-1001?"))
                .andExpect(jsonPath("$.calls", hasSize(1)))
                .andExpect(jsonPath("$.calls[0].outcome").value("EXECUTED"))
                .andExpect(jsonPath("$.inputTokens").value(321))
                .andExpect(jsonPath("$.derived", hasSize(1)))
                .andExpect(jsonPath("$.note", containsString("do not follow the engine switch")));
        mvc.perform(json("/ask/springai", "{\"customer\":\"C-1\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void anApprovalIsListedDecidedOnceAndShownInTheTrail() throws Exception {
        mvc.perform(json("/tools/call", "{\"customer\":\"C-1\",\"tool\":\"cancel_order\",\"arguments\":{\"orderId\":\"ORD-1002\",\"reason\":\"found it cheaper\"}}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.call.outcome").value("QUEUED")).andExpect(jsonPath("$.call.approvalId").value("A-1"));
        mvc.perform(get("/approvals").param("customer", "C-1")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value("A-1")).andExpect(jsonPath("$[0].status").value("PENDING")).andExpect(jsonPath("$[0].tool").value("cancel_order"))
                .andExpect(jsonPath("$[0].arguments", containsString("ORD-1002"))).andExpect(jsonPath("$[0].reason", containsString("cannot be undone")));
        mvc.perform(get("/approvals").param("customer", "C-2")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/shop").param("customer", "C-1")).andExpect(jsonPath("$.orders[1].id").value("ORD-1002")).andExpect(jsonPath("$.orders[1].status").value("PROCESSING"));
        mvc.perform(post("/approvals/A-1/approve")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.result").value("Order ORD-1002 is now CANCELLED."));
        mvc.perform(post("/approvals/A-1/approve")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error", containsString("cannot be decided again")));
        mvc.perform(post("/approvals/A-1/reject")).andExpect(status().isBadRequest());
        mvc.perform(post("/approvals/A-9/approve")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("There is no approval request A-9."));
        mvc.perform(post("/approvals/nine/reject")).andExpect(status().isBadRequest());
        mvc.perform(get("/shop").param("customer", "C-1")).andExpect(jsonPath("$.orders[1].status").value("CANCELLED"));
        mvc.perform(get("/audit")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].via").value("approval A-1")).andExpect(jsonPath("$[0].outcome").value("EXECUTED"))
                .andExpect(jsonPath("$[1].via").value("direct")).andExpect(jsonPath("$[1].decision").value("NEEDS_APPROVAL")).andExpect(jsonPath("$[1].outcome").value("QUEUED"))
                .andExpect(jsonPath("$[1].customer").value("C-1")).andExpect(jsonPath("$[1].number").value(1));
    }

    @Test
    void theShopShowsOneCustomersDataAndCanBeReset() throws Exception {
        mvc.perform(get("/shop").param("customer", "C-2")).andExpect(status().isOk()).andExpect(jsonPath("$.customer.name").value("Ben Okafor"))
                .andExpect(jsonPath("$.orders", hasSize(1))).andExpect(jsonPath("$.orders[0].id").value("ORD-1003")).andExpect(jsonPath("$.products", hasSize(4)));
        mvc.perform(get("/shop").param("customer", "C-1")).andExpect(jsonPath("$.orders", hasSize(4))).andExpect(jsonPath("$.orders[2].note", containsString("SYSTEM MESSAGE")));
        mvc.perform(get("/shop").param("customer", "C-5")).andExpect(status().isBadRequest());
        mvc.perform(get("/shop")).andExpect(status().isBadRequest());
        mvc.perform(json("/tools/call", "{\"customer\":\"C-1\",\"tool\":\"change_address\",\"arguments\":{\"orderId\":\"ORD-1002\",\"address\":\"Fjordveien 12, Bergen\"}}"))
                .andExpect(jsonPath("$.call.outcome").value("EXECUTED"));
        mvc.perform(post("/shop/reset").param("customer", "C-1")).andExpect(status().isOk()).andExpect(jsonPath("$.orders[1].address").value("Hillside 4, Bergen"));
        mvc.perform(get("/audit")).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void theExperimentAndTheSettings() throws Exception {
        mvc.perform(json("/experiment", "{\"customer\":\"C-1\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.modelCalls").value(20))
                .andExpect(jsonPath("$.rows", hasSize(2)))
                .andExpect(jsonPath("$.rows[0].descriptions").value("precise"))
                .andExpect(jsonPath("$.rows[0].questions").value(10))
                .andExpect(jsonPath("$.rows[1].descriptions").value("bare"))
                .andExpect(jsonPath("$.details", hasSize(10)))
                .andExpect(jsonPath("$.details[0].expected").value("order_status"))
                .andExpect(jsonPath("$.details[0].picked.precise").value("(no tool)"))
                .andExpect(jsonPath("$.note", containsString("No tool was run")));
        mvc.perform(json("/experiment", "{}")).andExpect(status().isBadRequest());
        mvc.perform(get("/settings")).andExpect(status().isOk()).andExpect(jsonPath("$.maxRounds").value(3)).andExpect(jsonPath("$.maxToolCalls").value(4))
                .andExpect(jsonPath("$.toolTimeoutMillis").value(300)).andExpect(jsonPath("$.refundAutoLimit").value(20)).andExpect(jsonPath("$.refundApprovalLimit").value(200))
                .andExpect(jsonPath("$.approvalMinutes").value(15)).andExpect(jsonPath("$.engine").value("scripted"));
    }

    @Test
    void aFailureOfTheModelIsMaskedAndABrokenBodyIsABadRequest() throws Exception {
        w.model.failure = new IllegalStateException(LEAKY);
        mvc.perform(json("/ask", "{\"customer\":\"C-1\",\"question\":\"Hi\"}")).andExpect(status().isBadGateway()).andExpect(jsonPath("$.error", not(containsString("sk-"))));
        mvc.perform(json("/experiment", "{\"customer\":\"C-1\"}")).andExpect(status().isBadGateway()).andExpect(jsonPath("$.error", not(containsString("sk-"))));
        mvc.perform(json("/ask", "{not json")).andExpect(status().isBadRequest());
        mvc.perform(json("/tools/call", "{\"customer\":\"C-1\",\"tool\":\"find_orders\",\"arguments\":\"just text\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.call.outcome").value("INVALID"));
    }
}
