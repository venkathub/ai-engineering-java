package com.aiengineering.llm_fundamentals.application;

import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.model.ChatRequest;
import com.aiengineering.llm_fundamentals.domain.model.ConversationRequest;
import com.aiengineering.llm_fundamentals.domain.model.Msg;
import com.aiengineering.llm_fundamentals.domain.model.ProviderResult;
import com.aiengineering.llm_fundamentals.domain.model.StreamChunk;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.domain.port.LlmChat;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The payoff of the ports: use cases are tested with plain Java fakes, no Spring, no provider, no API key. */
class ServicesWithFakePortsTest {
    /** Records what the application asked for. */
    static class FakeLlm implements LlmChat {
        final List<ChatRequest> seen = new ArrayList<>();

        @Override public ChatOutcome complete(ChatRequest r) { seen.add(r); return new ChatOutcome("fake answer", 7L, 3L, "end_turn"); }

        @Override public Flux<StreamChunk> stream(String system, String text) { return Flux.just(new StreamChunk.Text("a"), new StreamChunk.Usage(1, 2)); }

        @Override public String activeProvider() { return "Fake"; }
    }

    record FakeProvider(String id, boolean fails) implements ChatProvider {
        @Override public String displayName() { return id.toUpperCase(); }

        @Override public String model() { return "m-" + id; }

        @Override public ChatOutcome call(String prompt) {
            if (fails) throw new IllegalStateException("key sk-abcdef123456 expired");
            return new ChatOutcome("hi from " + id, 5L, 2L, "stop");
        }
    }

    @Test
    void chatSendsTheSystemPromptAndTheUserQuestion() {
        var llm = new FakeLlm();
        assertEquals("fake answer", new ChatService(llm).ask("What is a token?"));
        ChatRequest r = llm.seen.get(0);
        assertEquals(ChatService.SYSTEM_PROMPT, r.system());
        assertEquals(List.of(new Msg("user", "What is a token?")), r.messages());
    }

    @Test
    void streamPassesThroughTextThenUsage() {
        var chunks = new ChatService(new FakeLlm()).stream("q").collectList().block();
        assertEquals(List.of(new StreamChunk.Text("a"), new StreamChunk.Usage(1, 2)), chunks);
    }

    @Test
    void conversationValidatesBeforeCallingTheModel() {
        var llm = new FakeLlm();
        var service = new ConversationService(llm);
        assertThrows(IllegalArgumentException.class, () -> service.run(new ConversationRequest(null, List.of(new Msg("assistant", "x")), null)));
        assertTrue(llm.seen.isEmpty(), "the model must not be called for invalid input");
        var report = service.run(new ConversationRequest("rules", List.of(new Msg("user", "hi")), 50));
        assertEquals(50, report.maxTokensUsed());
        assertEquals(50, llm.seen.get(0).maxTokens());
    }

    @Test
    void oneFailingProviderDoesNotStopTheOthersAndItsKeyIsRedacted() {
        var service = new ProviderComparisonService(new ProviderRegistry(List.of(new FakeProvider("a", false), new FakeProvider("b", true))));
        List<ProviderResult> out = service.compare("hello");
        assertEquals(2, out.size());
        assertTrue(out.get(0).ok());
        assertFalse(out.get(1).ok());
        assertFalse(out.get(1).error().contains("sk-abcdef123456"), "API keys must never reach the response");
    }

    @Test
    void aThirdProviderNeedsNoChangeInTheService() {
        var service = new ProviderComparisonService(new ProviderRegistry(List.of(new FakeProvider("a", false), new FakeProvider("b", false), new FakeProvider("c", false))));
        assertEquals(3, service.compare("hello").size());
    }
}
