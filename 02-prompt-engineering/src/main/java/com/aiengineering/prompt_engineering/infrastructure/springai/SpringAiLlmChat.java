package com.aiengineering.prompt_engineering.infrastructure.springai;

import com.aiengineering.prompt_engineering.domain.model.ChatOutcome;
import com.aiengineering.prompt_engineering.domain.model.ChatRequest;
import com.aiengineering.prompt_engineering.domain.model.Msg;
import com.aiengineering.prompt_engineering.domain.port.LlmChat;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The only class in this module that builds Spring AI chat requests.
 * <b>How</b>: {@code client.prompt().system(..).messages(..).call().chatResponse()}; the response carries the text AND the token usage.
 */
@Component
public class SpringAiLlmChat implements LlmChat {
    private final ChatClient client;

    public SpringAiLlmChat(ChatClient.Builder builder) {
        this.client = builder.build();
    }

    @Override
    public ChatOutcome complete(ChatRequest req) {
        var spec = client.prompt();
        if (req.system() != null && !req.system().isBlank()) spec = spec.system(req.system());
        spec = spec.messages(toMessages(req.messages()));
        if (req.maxTokens() != null) spec = spec.options(AnthropicChatOptions.builder().maxTokens(req.maxTokens()));
        return ChatResponses.toOutcome(spec.call().chatResponse());
    }

    private static List<Message> toMessages(List<Msg> messages) {
        return messages.stream()
                .map(m -> "assistant".equals(m.role()) ? (Message) new AssistantMessage(m.content()) : new UserMessage(m.content()))
                .toList();
    }
}
