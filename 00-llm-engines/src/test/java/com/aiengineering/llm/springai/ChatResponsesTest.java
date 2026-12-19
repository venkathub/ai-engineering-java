package com.aiengineering.llm.springai;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChatResponsesTest {
    @Test
    void aSpringAiResponseBecomesAnOutcomeWithTokenCounts() {
        var response = new ChatResponse(List.of(new Generation(new AssistantMessage("hello"))),
                ChatResponseMetadata.builder().usage(new DefaultUsage(12, 3)).build());
        var o = ChatResponses.toOutcome(response);
        assertThat(o.answer()).isEqualTo("hello");
        assertThat(o.inputTokens()).isEqualTo(12);
        assertThat(o.outputTokens()).isEqualTo(3);
        assertThat(o.totalTokens()).isEqualTo(15);
    }
}
