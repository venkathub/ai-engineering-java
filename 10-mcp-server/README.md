# 10 - MCP Server (Model Context Protocol)

| Question | Answer |
|---|---|
| **What** | Expose your tools/data through the open MCP standard so ANY AI client (Claude Desktop, IDEs, your agents) can use them. |
| **Why** | Write a tool once, reuse everywhere; avoids per-client custom integrations. |
| **When** | When multiple AI apps need the same capability (e.g. company knowledge, ticketing). |
| **Where** | A Spring Boot app with the MCP server starter, over HTTP (SSE/streamable) or stdio. |
| **Who** | Server owner = the team owning the capability. Clients = anyone authorized. Authenticate clients! |
| **Which** | MCP primitives: Tools (actions), Resources (data), Prompts (templates). |
| **How** | Annotate methods; the starter publishes them via the MCP protocol. |

Files: `CompanyDirectoryTools`. Run on port 8090, then do module 11.
