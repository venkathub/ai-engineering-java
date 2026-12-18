# 17 - Multi-Provider (Anthropic, OpenAI, Ollama, AWS Bedrock)

| Question | Answer |
|---|---|
| **What** | Run the SAME application code on different LLM providers by changing configuration only. |
| **Why** | Avoid vendor lock-in, meet data-residency rules, run free locally (Ollama), use enterprise AWS (Bedrock), and have a fallback provider. |
| **When** | Procurement/compliance changes, outages, cost optimization, offline development. |
| **Where** | `application-<profile>.yml` files select `spring.ai.model.chat`. |
| **Who** | Platform team chooses approved providers; developers write provider-agnostic code. |
| **Which** | `anthropic` (default), `openai`, `ollama` (local, free), `bedrock` (needs AWS creds + model access). |
| **How** | `--spring.profiles.active=ollama` then GET `/provider` and `/ask?q=...`. |

Ollama: install from ollama.com, `ollama pull llama3.2`, then use the `ollama` profile (no key needed).
Bedrock: use the AWS credential chain (env/SSO). Never put keys in files. Model ids must be enabled in your account/region - verify in the Bedrock console.
