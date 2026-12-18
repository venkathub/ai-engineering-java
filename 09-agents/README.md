# 09 - AI Agents

| Question | Answer |
|---|---|
| **What** | A program where the LLM plans steps, calls tools, observes results and repeats until a goal is met. |
| **Why** | Handles open-ended tasks (research, triage, multi-system workflows) that fixed code paths can't. |
| **When** | Only when the path can't be predetermined. Prefer simple workflows (chain/route) when possible - cheaper, safer. |
| **Where** | Orchestrator service with tools, memory and guardrails. |
| **Who** | Agent acts on behalf of a user; define its authority explicitly. |
| **Which** | Patterns: prompt chaining, routing, parallelization, orchestrator-workers, evaluator-optimizer. |
| **How** | Loop: think -> act (tool) -> observe -> stop condition (max steps, budget, goal reached). |

Files: `AgentLoop`, `WorkflowPatterns`, `AgentBudget`.
