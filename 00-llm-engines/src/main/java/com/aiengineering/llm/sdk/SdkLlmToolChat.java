package com.aiengineering.llm.sdk;

import com.aiengineering.llm.chat.LlmToolChat;
import com.aiengineering.llm.chat.ToolOutcome;
import com.aiengineering.llm.chat.ToolRequest;
import com.aiengineering.llm.tools.PlainToolMapping;
import com.aiengineering.sdkllm.AnthropicSdk;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** <b>Adapter</b>: tool calls through Anthropic's official Java SDK and its typed builders ({@code Tool}, {@code ToolChoice}, {@code ToolUseBlock}). */
@Component
public class SdkLlmToolChat implements LlmToolChat {
    private final AnthropicSdk sdk;
    private final int defaultMaxTokens;

    public SdkLlmToolChat(AnthropicSdk sdk, @Value("${spring.ai.anthropic.chat.options.max-tokens:4096}") int defaultMaxTokens) {
        this.sdk = sdk;
        this.defaultMaxTokens = defaultMaxTokens;
    }

    @Override
    public ToolOutcome complete(ToolRequest request) {
        return PlainToolMapping.toOutcome(sdk.sendTools(PlainToolMapping.toClient(request, defaultMaxTokens)));
    }

    @Override
    public String activeProvider() {
        return "anthropic-java (official SDK)";
    }
}
