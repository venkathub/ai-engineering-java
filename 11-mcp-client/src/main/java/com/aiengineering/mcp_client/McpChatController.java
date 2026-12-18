package com.aiengineering.mcp_client;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** GET /ask?q=... - try "Which department is Asha Rao in?" (start module 10 first). */
@RestController
public class McpChatController {
    private final McpChatService service;
    private final org.springframework.ai.tool.ToolCallbackProvider tools;

    public McpChatController(McpChatService service, org.springframework.ai.tool.ToolCallbackProvider tools) {
        this.service = service;
        this.tools = tools;
    }

    /** Tools discovered from the connected MCP server(s) - note these descriptions are injected into the model prompt. */
    @GetMapping("/tools")
    public java.util.List<java.util.Map<String, String>> tools() {
        return java.util.Arrays.stream(tools.getToolCallbacks())
                .map(t -> java.util.Map.of("name", t.getToolDefinition().name(), "description", t.getToolDefinition().description()))
                .toList();
    }

    @GetMapping("/ask")
    public String ask(@RequestParam String q) { return service.ask(q); }
}
