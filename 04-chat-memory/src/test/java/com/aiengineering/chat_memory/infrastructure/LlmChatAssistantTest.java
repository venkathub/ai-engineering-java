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
}
