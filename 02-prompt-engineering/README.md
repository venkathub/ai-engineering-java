# 02 - Prompt Engineering

| Question | Answer |
|---|---|
| **What** | Designing the instructions given to an LLM so it behaves reliably. |
| **Why** | Prompt quality is the cheapest lever for accuracy, safety and cost. |
| **When** | Every time you add or change an AI feature. Prompts are versioned like code. |
| **Where** | External `.st` template files in `src/main/resources/prompts/` (not hard-coded strings). |
| **Who** | AI engineers write; domain experts review; QA evaluates (see module 13). |
| **Which** | Techniques: zero-shot, few-shot, chain-of-thought, role prompting, delimiters. |
| **How** | `PromptTemplate` renders variables into text; `ChatClient` sends it. |

## Files
`PromptTemplates` (versioned templates), `FewShotService` (examples in prompt), `PromptRegistry` (versioning/A-B).
