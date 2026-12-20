package com.aiengineering.chat_memory.infrastructure;

import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.model.Usage;
import com.aiengineering.chat_memory.infrastructure.llm.LlmChatAssistant;
import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.llm.chat.Msg;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** The adapter between this module's turns and the shared {@link LlmChat} request. A fake LlmChat captures what would go to the provider. */
class LlmChatAssistantTest {
    @Test
    void everyTurnBecomesOneWireMessageInOrderAndTheSystemPromptStaysSeparate() {
        var sent = new AtomicReference<ChatRequest>();
        LlmChat llm = request -> {
            sent.set(request);
            return new ChatOutcome("Your name is Asha.", 42L, 7L, "END_TURN");
        };
        var reply = new LlmChatAssistant(llm).reply("Be brief.",
                List.of(Turn.user("My name is Asha."), Turn.assistant("Hello Asha."), Turn.user("What is my name?")));

        assertThat(sent.get().system()).isEqualTo("Be brief.");
        assertThat(sent.get().messages()).containsExactly(new Msg("user", "My name is Asha."), new Msg("assistant", "Hello Asha."), new Msg("user", "What is my name?"));
        assertThat(sent.get().maxTokens()).as("the shared default output cap applies").isNull();
        assertThat(sent.get().jsonSchema()).isNull();
        assertThat(reply.text()).isEqualTo("Your name is Asha.");
        assertThat(reply.usage()).isEqualTo(new Usage(42, 7));
        assertThat(reply.finishReason()).isEqualTo("end_turn");
    }

    @Test
    void missingTokenCountsBecomeZeroInsteadOfANullPointer() {
        LlmChat llm = request -> new ChatOutcome("hi", null, null, null);
        var reply = new LlmChatAssistant(llm).reply("s", List.of(Turn.user("hello")));
        assertThat(reply.usage()).isEqualTo(Usage.NONE);
        assertThat(reply.finishReason()).isNull();
    }

    @Test
    void aStreamPassesTextOnAsItArrivesThenEndsWithTheWholeReply() {
        var sent = new AtomicReference<ChatRequest>();
        LlmChat llm = new LlmChat() {
            @Override public ChatOutcome complete(ChatRequest request) { throw new AssertionError("a stream must not make a blocking call"); }
            @Override public reactor.core.publisher.Flux<com.aiengineering.llm.chat.StreamChunk> stream(ChatRequest request) {
                sent.set(request);
                return reactor.core.publisher.Flux.just(new com.aiengineering.llm.chat.StreamChunk.Text("Hel"), new com.aiengineering.llm.chat.StreamChunk.Text("lo"),
                        new com.aiengineering.llm.chat.StreamChunk.Usage(12, 3));
            }
        };
        var chunks = new LlmChatAssistant(llm).stream("Be brief.", List.of(Turn.user("hi"), Turn.assistant("yes?"), Turn.user("greet me"))).collectList().block();
        assertThat(sent.get().messages()).hasSize(3);
        assertThat(sent.get().system()).isEqualTo("Be brief.");
        assertThat(chunks).containsExactly(new com.aiengineering.chat_memory.domain.model.ReplyChunk.Text("Hel"), new com.aiengineering.chat_memory.domain.model.ReplyChunk.Text("lo"),
                new com.aiengineering.chat_memory.domain.model.ReplyChunk.Done(new com.aiengineering.chat_memory.domain.model.Reply("Hello", new Usage(12, 3), null)));
    }

    @Test
    void aStreamThatFailsPassesTheFailureOnAndNeverSaysDone() {
        LlmChat llm = new LlmChat() {
            @Override public ChatOutcome complete(ChatRequest request) { throw new AssertionError(); }
            @Override public reactor.core.publisher.Flux<com.aiengineering.llm.chat.StreamChunk> stream(ChatRequest request) {
                return reactor.core.publisher.Flux.<com.aiengineering.llm.chat.StreamChunk>just(new com.aiengineering.llm.chat.StreamChunk.Text("Hel"))
                        .concatWith(reactor.core.publisher.Flux.error(new IllegalStateException("connection reset")));
            }
        };
        var seen = new java.util.ArrayList<com.aiengineering.chat_memory.domain.model.ReplyChunk>();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new LlmChatAssistant(llm).stream("s", List.of(Turn.user("hi"))).doOnNext(seen::add).blockLast())
                .hasMessage("connection reset");
        assertThat(seen).containsExactly(new com.aiengineering.chat_memory.domain.model.ReplyChunk.Text("Hel"));
    }
}
