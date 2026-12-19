package com.aiengineering.prompt_engineering.infrastructure.sdk;

import com.aiengineering.prompt_engineering.domain.model.ChatOutcome;
import com.aiengineering.prompt_engineering.domain.model.ChatRequest;
import com.aiengineering.prompt_engineering.domain.port.LlmChat;
import com.aiengineering.plainllm.MessagesRequest;
import com.aiengineering.plainllm.Turn;
import com.aiengineering.sdkllm.AnthropicSdk;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The {@link LlmChat} port through the OFFICIAL Anthropic Java SDK (no Spring AI). Selected with {@code app.llm.engine=sdk} or at runtime. */
@Component
public class SdkLlmChat implements LlmChat {
    private final AnthropicSdk sdk;
    private final int defaultMaxTokens;

    public SdkLlmChat(AnthropicSdk sdk, @Value("${spring.ai.anthropic.chat.options.max-tokens:4096}") int defaultMaxTokens) {
        this.sdk = sdk;
        this.defaultMaxTokens = defaultMaxTokens;
    }

    @Override
    public ChatOutcome complete(ChatRequest req) {
        var r = sdk.send(new MessagesRequest(req.system(), req.messages().stream().map(m -> new Turn(m.role(), m.content())).toList(),
                req.maxTokens() != null ? req.maxTokens() : defaultMaxTokens, null));
        return new ChatOutcome(r.text(), r.inputTokens(), r.outputTokens(), r.stopReason());
    }
}
