package com.aiengineering.llm.plain;

import com.aiengineering.llm.chat.LlmToolChat;
import com.aiengineering.llm.chat.ToolOutcome;
import com.aiengineering.llm.chat.ToolRequest;
import com.aiengineering.llm.tools.PlainToolMapping;
import com.aiengineering.plainllm.AnthropicMessages;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** <b>Adapter</b>: tool calls over the JDK HttpClient. The JSON it sends is written out in {@code ToolWire} (00-plain-llm): read that to see the wire format. */
@Component
public class PlainLlmToolChat implements LlmToolChat {
    private final AnthropicMessages client;
    private final int defaultMaxTokens;

    public PlainLlmToolChat(AnthropicMessages client, @Value("${spring.ai.anthropic.chat.options.max-tokens:4096}") int defaultMaxTokens) {
        this.client = client;
        this.defaultMaxTokens = defaultMaxTokens;
    }

    @Override
    public ToolOutcome complete(ToolRequest request) {
        return PlainToolMapping.toOutcome(client.sendTools(PlainToolMapping.toClient(request, defaultMaxTokens)));
    }

    @Override
    public String activeProvider() {
        return "plain-java (direct HTTP)";
    }
}
