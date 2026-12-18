# 13 - Evaluation (Evals)

| Question | Answer |
|---|---|
| **What** | Automated measurement of AI quality: correctness, groundedness, relevance, safety. |
| **Why** | LLM output is non-deterministic; without evals you cannot know if a prompt/model/chunking change helped or hurt. "Unit tests for AI". |
| **When** | On every PR (small golden set) and nightly (large set); also sample production traffic. |
| **Where** | `src/test` + a golden dataset (JSON/CSV) of question -> expected facts/sources. |
| **Who** | Domain experts curate the dataset; engineers automate; leads set pass thresholds. |
| **Which** | Metrics: exact/keyword match, retrieval hit-rate@k, LLM-as-judge (relevance, faithfulness), latency, cost. |
| **How** | Run questions, score, compare to baseline, fail the build on regression. |

Files: `GoldenSetRunner`, `LlmJudgeEvaluator`, `RetrievalMetrics`.
