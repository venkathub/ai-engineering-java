# 08 - Tool / Function Calling

| Question | Answer |
|---|---|
| **What** | Let the LLM ask YOUR code to run functions (get weather, query orders, create ticket). |
| **Why** | LLMs can't access live data or take actions by themselves. Tools bridge that gap. |
| **When** | Whenever the answer needs fresh data or a side effect. |
| **Where** | Methods annotated with `@Tool`, registered on the `ChatClient` call. |
| **Who** | The model DECIDES to call; your code EXECUTES. Treat model-chosen arguments as untrusted input. |
| **Which** | Read-only tools first; require human approval for destructive tools. |
| **How** | `chatClient.prompt().tools(new MyTools())` - Spring AI describes the tools to the model and runs the loop. |

Files: `OrderTools`, `ToolChatService`, `ToolSafetyPolicy`.
