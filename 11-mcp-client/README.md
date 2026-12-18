# 11 - MCP Client

| Question | Answer |
|---|---|
| **What** | Let YOUR Spring AI app discover and call tools hosted on MCP servers. |
| **Why** | Reuse capabilities built by other teams without copying code. |
| **When** | When your agent needs external capabilities (files, DBs, SaaS) already offered as MCP servers. |
| **Where** | MCP client starter auto-connects to servers listed in `application.yml`. |
| **Who** | You must trust (or sandbox) each server: their tool descriptions are injected into the model prompt (prompt-injection risk). |
| **Which** | Allow-list servers and tools; prefer read-only. |
| **How** | Inject `ToolCallbackProvider`, pass it to `ChatClient...toolCallbacks(provider)`. |

Start module 10 first (port 8090). Files: `McpChatService`.
