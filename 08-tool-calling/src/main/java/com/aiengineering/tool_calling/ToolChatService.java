package com.aiengineering.tool_calling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

/**
 * Chat with tools enabled.
 *
 * <ul>
 *   <li><b>What</b>: sends the question plus tool definitions; Spring AI loops until the model gives a final answer.</li>
 *   <li><b>Why</b>: hides the "model asks -> we run -> send result back" cycle.</li>
 *   <li><b>When</b>: per request, tools are attached explicitly (least privilege).</li>
 *   <li><b>Where</b>: service layer.</li>
 *   <li><b>Who</b>: production: pass the end user's identity into tool execution for authorization.</li>
 *   <li><b>Which</b>: log every tool call (audit trail) - this app's log shows them at DEBUG.</li>
 *   <li><b>How</b>: {@code chatClient.prompt().user(q).tools(orderTools).call().content()}.</li>
 * </ul>
 */
@Service
public class ToolChatService {
    private static final Logger log = LoggerFactory.getLogger(ToolChatService.class);


    private final ChatClient chatClient;
    private final OrderTools orderTools;

    public ToolChatService(ChatClient.Builder builder, OrderTools orderTools) {
        this.chatClient = builder.defaultSystem("You are an order assistant. Use tools for order data. Never claim an action happened unless a tool said so.").build();
        this.orderTools = orderTools;
    }

    public String ask(String question) {
        log.debug("tool chat: attaching OrderTools to this ONE request (least privilege); the model may call them zero or more times");
        return chatClient.prompt().user(question).tools(orderTools).call().content();
    }
}
