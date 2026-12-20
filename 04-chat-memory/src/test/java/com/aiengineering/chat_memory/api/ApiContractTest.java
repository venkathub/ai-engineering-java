package com.aiengineering.chat_memory.api;

import com.aiengineering.chat_memory.domain.model.Reply;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.model.Usage;
import com.aiengineering.chat_memory.domain.rule.SummaryPrompt;
import com.aiengineering.chat_memory.infrastructure.memory.InMemoryConversationStore;
import com.aiengineering.chat_memory.infrastructure.memory.InMemorySummaryStore;
import com.aiengineering.chat_memory.support.ScriptedAssistant;
import com.aiengineering.chat_memory.support.Wiring;
import com.aiengineering.labguards.ApiExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every endpoint through Spring MVC. Real controller, service, trimmer, in-memory store and error mapping; only the model is a fake. */
class ApiContractTest {
    private static final String LEAKY = "upstream said: key sk-abcdef123456 is invalid";

    /** Echoes how many messages it was sent, so a test can tell from the answer whether history travelled. */
    static class FakeAssistant extends ScriptedAssistant {
        boolean fail;

        @Override
        public Reply reply(String system, List<Turn> messages) {
            if (fail) throw new IllegalStateException(LEAKY);
            if (SummaryPrompt.SYSTEM.equals(system)) return super.reply(system, messages);
            received.add(List.copyOf(messages));
            systems.add(system);
            return new Reply("saw " + messages.size() + " message(s)", new Usage(100L * messages.size(), 12), "end_turn");
        }
    }

    private MockMvc mvc;
    private FakeAssistant model;

    @BeforeEach
    void wire() {
        model = new FakeAssistant();
        var chat = Wiring.chat(new InMemoryConversationStore(), new InMemorySummaryStore(), model, 20);
        mvc = MockMvcBuilders.standaloneSetup(new ConversationController(chat)).setControllerAdvice(new ApiExceptionHandler()).build();
    }

    private static MockHttpServletRequestBuilder json(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    // ------------------------------------------------------------------ send

    @Test
    void sendAnswersAndReportsWhatWasSentStoredAndSpent() throws Exception {
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"My name is Asha.\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").value("demo-1"))
                .andExpect(jsonPath("$.user").value("anonymous"))
                .andExpect(jsonPath("$.answer").value("saw 1 message(s)"))
                .andExpect(jsonPath("$.memory").value(true))
                .andExpect(jsonPath("$.strategy").value("window"))
                .andExpect(jsonPath("$.summary").doesNotExist())
                .andExpect(jsonPath("$.summaryUsage.inputTokens").value(0))
                .andExpect(jsonPath("$.historySent").value(0))
                .andExpect(jsonPath("$.historyDropped").value(0))
                .andExpect(jsonPath("$.storedMessages").value(2))
                .andExpect(jsonPath("$.window").value(20))
                .andExpect(jsonPath("$.estimatedTokens").isNumber())
                .andExpect(jsonPath("$.usage.inputTokens").value(100))
                .andExpect(jsonPath("$.usage.outputTokens").value(12))
                .andExpect(jsonPath("$.finishReason").value("end_turn"))
                .andExpect(jsonPath("$.store").value("memory"));
    }

    @Test
    void theSecondSendCarriesTheFirstTurnAndCostsMoreInputTokens() throws Exception {
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"My name is Asha.\"}")).andExpect(status().isOk());
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"What is my name?\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("saw 3 message(s)"))
                .andExpect(jsonPath("$.historySent").value(2))
                .andExpect(jsonPath("$.storedMessages").value(4))
                .andExpect(jsonPath("$.usage.inputTokens").value(300));
    }

    @Test
    void memoryFalseIsAStatelessCall() throws Exception {
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"My name is Asha.\"}")).andExpect(status().isOk());
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"What is my name?\",\"memory\":false}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("saw 1 message(s)"))
                .andExpect(jsonPath("$.memory").value(false));
        mvc.perform(get("/conversations/demo-1/messages")).andExpect(jsonPath("$.count").value(2));
    }

    @Test
    void theWindowFieldLimitsTheHistoryThatIsSent() throws Exception {
        for (int i = 0; i < 3; i++) mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"q\"}")).andExpect(status().isOk());
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"q\",\"window\":2}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("saw 3 message(s)"))
                .andExpect(jsonPath("$.historySent").value(2))
                .andExpect(jsonPath("$.historyDropped").value(4))
                .andExpect(jsonPath("$.window").value(2))
                .andExpect(jsonPath("$.storedMessages").value(8));
    }

    // ------------------------------------------------------------------ isolation

    @Test
    void theUserHeaderSeparatesConversationsWithTheSameId() throws Exception {
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"My salary is 90000.\"}").header("X-User-Id", "asha")).andExpect(status().isOk());
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"What is the salary?\"}").header("X-User-Id", "ravi")).andExpect(status().isOk())
                .andExpect(jsonPath("$.user").value("ravi"))
                .andExpect(jsonPath("$.answer").value("saw 1 message(s)"));
        mvc.perform(get("/conversations/demo-1/messages").header("X-User-Id", "ravi")).andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.messages[0].text").value("What is the salary?"));
        mvc.perform(get("/conversations/demo-1/messages")).andExpect(jsonPath("$.count").value(0));
        mvc.perform(get("/conversations").header("X-User-Id", "asha")).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/conversations")).andExpect(jsonPath("$.length()").value(0));
    }

    // ------------------------------------------------------------------ free endpoints

    @Test
    void previewReturnsTheMessageListWithoutCallingTheModel() throws Exception {
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"My name is Asha.\"}")).andExpect(status().isOk());
        mvc.perform(json("/conversations/demo-1/preview", "{\"message\":\"What is my name?\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.system").value("Be brief."))
                .andExpect(jsonPath("$.messages.length()").value(3))
                .andExpect(jsonPath("$.messages[0].role").value("USER"))
                .andExpect(jsonPath("$.messages[0].text").value("My name is Asha."))
                .andExpect(jsonPath("$.messages[1].role").value("ASSISTANT"))
                .andExpect(jsonPath("$.messages[2].text").value("What is my name?"))
                .andExpect(jsonPath("$.storedMessages").value(2))
                .andExpect(jsonPath("$.historySent").value(2))
                .andExpect(jsonPath("$.estimatedTokens").isNumber());
        assertThat(model.received).as("one send, no call for the preview").hasSize(1);
    }

    @Test
    void historyListsTheStoredTurnsOldestFirst() throws Exception {
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"hello\"}")).andExpect(status().isOk());
        mvc.perform(get("/conversations/demo-1/messages")).andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").value("demo-1"))
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.messages[0].role").value("USER"))
                .andExpect(jsonPath("$.messages[0].text").value("hello"))
                .andExpect(jsonPath("$.messages[1].role").value("ASSISTANT"))
                .andExpect(jsonPath("$.estimatedTokens").isNumber())
                .andExpect(jsonPath("$.store").value("memory"));
        mvc.perform(get("/conversations/never-used/messages")).andExpect(status().isOk()).andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void deleteForgetsTheConversationAndIsSafeToRepeat() throws Exception {
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"hello\"}")).andExpect(status().isOk());
        mvc.perform(delete("/conversations/demo-1")).andExpect(status().isOk()).andExpect(jsonPath("$.deletedMessages").value(2));
        mvc.perform(delete("/conversations/demo-1")).andExpect(status().isOk()).andExpect(jsonPath("$.deletedMessages").value(0));
        mvc.perform(get("/conversations/demo-1/messages")).andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void conversationsAndSettingsAreListed() throws Exception {
        mvc.perform(json("/conversations/b/messages", "{\"message\":\"hello\"}")).andExpect(status().isOk());
        mvc.perform(json("/conversations/a/messages", "{\"message\":\"hello\"}")).andExpect(status().isOk());
        mvc.perform(get("/conversations")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].conversationId").value("a")).andExpect(jsonPath("$[0].messages").value(2))
                .andExpect(jsonPath("$[1].conversationId").value("b"));
        mvc.perform(get("/memory")).andExpect(status().isOk())
                .andExpect(jsonPath("$.store").value("memory"))
                .andExpect(jsonPath("$.defaultWindow").value(20))
                .andExpect(jsonPath("$.defaultBudget").value(400))
                .andExpect(jsonPath("$.maxBudget").value(100000))
                .andExpect(jsonPath("$.summaryBatch").value(4))
                .andExpect(jsonPath("$.strategies.length()").value(4))
                .andExpect(jsonPath("$.maxWindow").value(100))
                .andExpect(jsonPath("$.maxMessageChars").value(4000))
                .andExpect(jsonPath("$.system").value("Be brief."));
    }

    // ------------------------------------------------------------------ strategies

    @Test
    void theStrategyFieldChoosesHowHistoryIsTrimmedAndIsEchoedInTheResult() throws Exception {
        for (int i = 0; i < 5; i++) mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"q\"}")).andExpect(status().isOk());
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"q\",\"strategy\":\"tokens\",\"budget\":12}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("tokens"))
                .andExpect(jsonPath("$.budget").value(12))
                .andExpect(jsonPath("$.historyDropped").value(org.hamcrest.Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.storedMessages").value(12));
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"q\",\"strategy\":\"summary\",\"window\":4}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("summary"))
                .andExpect(jsonPath("$.summary").value("summary 1"))
                .andExpect(jsonPath("$.summarisedMessages").value(8))
                .andExpect(jsonPath("$.summaryUsage.inputTokens").value(200))
                .andExpect(jsonPath("$.historySent").value(4))
                .andExpect(jsonPath("$.storedMessages").value(14));
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"q\",\"strategy\":\"springai\",\"window\":4}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("springai"))
                .andExpect(jsonPath("$.storedMessages").value(4));
        mvc.perform(get("/conversations/demo-1/messages")).andExpect(jsonPath("$.count").value(4));
    }

    @Test
    void compareListsEveryStrategyForFree() throws Exception {
        for (int i = 0; i < 5; i++) mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"q\"}")).andExpect(status().isOk());
        int calls = model.received.size();
        mvc.perform(json("/conversations/demo-1/compare", "{\"message\":\"q\",\"window\":4,\"budget\":12}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.storedMessages").value(10))
                .andExpect(jsonPath("$.window").value(4))
                .andExpect(jsonPath("$.budget").value(12))
                .andExpect(jsonPath("$.strategies.length()").value(4))
                .andExpect(jsonPath("$.strategies[0].strategy").value("all"))
                .andExpect(jsonPath("$.strategies[0].historySent").value(10))
                .andExpect(jsonPath("$.strategies[1].strategy").value("window"))
                .andExpect(jsonPath("$.strategies[1].historySent").value(4))
                .andExpect(jsonPath("$.strategies[2].strategy").value("tokens"))
                .andExpect(jsonPath("$.strategies[3].strategy").value("summary"))
                .andExpect(jsonPath("$.strategies[3].summaryDue").value(true))
                .andExpect(jsonPath("$.strategies[3].note").isString());
        assertThat(model.received).hasSize(calls);
        assertThat(model.summaryRequests).isEmpty();
    }

    @Test
    void previewReportsTheStrategyAndWhetherASummaryIsDue() throws Exception {
        for (int i = 0; i < 5; i++) mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"q\"}")).andExpect(status().isOk());
        mvc.perform(json("/conversations/demo-1/preview", "{\"message\":\"q\",\"strategy\":\"summary\",\"window\":4}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("summary"))
                .andExpect(jsonPath("$.summaryDue").value(true))
                .andExpect(jsonPath("$.summarisedMessages").value(0));
        assertThat(model.summaryRequests).isEmpty();
    }

    // ------------------------------------------------------------------ streaming

    private String sse(String url, String body) throws Exception {
        var started = mvc.perform(json(url, body)).andExpect(request().asyncStarted()).andReturn();
        return mvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void theStreamSendsDeltasThenTheResultAndTheTurnIsStored() throws Exception {
        String body = sse("/conversations/demo-1/messages/stream", "{\"message\":\"My name is Asha.\"}");
        assertThat(body).contains("event:delta").contains("\"text\":\"saw 1 me\"").contains("event:result")
                .contains("\"answer\":\"saw 1 message(s)\"").contains("\"storedMessages\":2").contains("\"inputTokens\":100");
        assertThat(body.indexOf("event:delta")).isLessThan(body.indexOf("event:result"));
        assertThat(body).doesNotContain("event:problem");
        mvc.perform(get("/conversations/demo-1/messages")).andExpect(jsonPath("$.count").value(2));
    }

    @Test
    void aBrokenStreamEndsWithAMaskedProblemAndStoresNothing() throws Exception {
        model.streamFailureAfterPieces = new IllegalStateException(LEAKY);
        String body = sse("/conversations/demo-1/messages/stream", "{\"message\":\"hi\"}");
        assertThat(body).contains("event:delta").contains("event:problem").contains("The turn was not saved").doesNotContain("sk-abcdef123456").doesNotContain("event:result");
        mvc.perform(get("/conversations/demo-1/messages")).andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void aBadStreamRequestIsAPlain400NotAStream() throws Exception {
        mvc.perform(json("/conversations/demo-1/messages/stream", "{\"message\":\"\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(containsString("Message must be")));
        mvc.perform(json("/conversations/demo-1/messages/stream", "{\"message\":\"hi\",\"strategy\":\"magic\"}")).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ errors

    @Test
    void badInputIs400WithAReasonAndNoModelCall() throws Exception {
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(containsString("Message must be")));
        mvc.perform(json("/conversations/demo-1/messages", "{}")).andExpect(status().isBadRequest());
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"hi\",\"window\":101}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(containsString("Window")));
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"hi\",\"window\":-1}")).andExpect(status().isBadRequest());
        mvc.perform(json("/conversations/bad%20id/messages", "{\"message\":\"hi\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(containsString("Conversation id")));
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"hi\"}").header("X-User-Id", "a b")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(containsString("User id")));
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"hi\",\"strategy\":\"magic\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(containsString("Strategy must be one of")));
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"hi\",\"budget\":100001}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(containsString("Budget")));
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"hi\",\"strategy\":\"springai\",\"window\":1}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(containsString("at least 2")));
        mvc.perform(json("/conversations/demo-1/compare", "{\"message\":\"\"}")).andExpect(status().isBadRequest());
        mvc.perform(json("/conversations/demo-1/messages", "not json")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(containsString("not valid JSON")));
        mvc.perform(json("/conversations/demo-1/preview", "{\"message\":\" \"}")).andExpect(status().isBadRequest());
        mvc.perform(get("/conversations/bad%20id/messages")).andExpect(status().isBadRequest());
        mvc.perform(delete("/conversations/bad%20id")).andExpect(status().isBadRequest());
        assertThat(model.received).isEmpty();
    }

    @Test
    void anUpstreamFailureIs502WithTheKeyMaskedAndNothingStored() throws Exception {
        model.fail = true;
        mvc.perform(json("/conversations/demo-1/messages", "{\"message\":\"hi\"}")).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error").value(not(containsString("sk-abcdef123456"))));
        mvc.perform(get("/conversations/demo-1/messages")).andExpect(jsonPath("$.count").value(0));
    }
}
