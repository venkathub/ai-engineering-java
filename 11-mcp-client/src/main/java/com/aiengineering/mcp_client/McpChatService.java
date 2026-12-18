package com.aiengineering.mcp_client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.stereotype.Service;

/**
 * Chat that can use tools discovered from remote MCP servers.
 *
 * <ul>
 *   <li><b>What</b>: ChatClient + tools provided over MCP.</li>
 *   <li><b>Why</b>: demonstrates the "USB-C for AI tools" idea end to end with module 10.</li>
 *   <li><b>When</b>: per request; tools are fetched from connected servers.</li>
 *   <li><b>Where</b>: service layer.</li>
 *   <li><b>Who</b>: you must trust the server; its tool descriptions go into the model prompt.</li>
 *   <li><b>Which</b>: filter tools by name allow-list before handing them to the model (learner TODO).</li>
 *   <li><b>How</b>: {@code toolCallbacks(provider)} on the prompt.</li>
 * </ul>
 */
@Service
public class McpChatService {
    private static final Logger log = LoggerFactory.getLogger(McpChatService.class);


    private final ChatClient chatClient;
    private final ToolCallbackProvider mcpTools;

    public McpChatService(ChatClient.Builder builder, ToolCallbackProvider mcpTools) {
        this.chatClient = builder.build();
        this.mcpTools = mcpTools;
    }

    public String ask(String question) {
        log.debug("MCP client: handing {} remote tool(s) to the model for this request", mcpTools.getToolCallbacks().length);
        // TODO(learner): wrap mcpTools so only an allow-list of tool names is exposed.
        return chatClient.prompt().user(question).toolCallbacks(mcpTools).call().content();
    }
}
