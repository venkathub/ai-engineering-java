package com.aiengineering.prompt_engineering.infrastructure.plain;

import com.aiengineering.plainllm.AnthropicMessages;
import com.aiengineering.plainllm.MessagesRequest;
import com.aiengineering.plainllm.Turn;
import com.aiengineering.prompt_engineering.domain.model.ChatOutcome;
import com.aiengineering.prompt_engineering.domain.model.ChatRequest;
import com.aiengineering.prompt_engineering.domain.port.LlmChat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The {@link LlmChat} port without Spring AI: {@code 00-plain-llm} sends the messages to Anthropic directly. Active when {@code app.llm.engine=plain}. */
@Component
public class PlainLlmChat implements LlmChat {
    private final AnthropicMessages client;
    private final int defaultMaxTokens;

    public PlainLlmChat(AnthropicMessages client, @Value("${spring.ai.anthropic.chat.options.max-tokens:4096}") int defaultMaxTokens) {
        this.client = client;
        this.defaultMaxTokens = defaultMaxTokens;
    }

    @Override
    public ChatOutcome complete(ChatRequest req) {
        var r = client.send(new MessagesRequest(req.system(), req.messages().stream().map(m -> new Turn(m.role(), m.content())).toList(),
                req.maxTokens() != null ? req.maxTokens() : defaultMaxTokens, null));
        return new ChatOutcome(r.text(), r.inputTokens(), r.outputTokens(), r.stopReason());
    }
}
