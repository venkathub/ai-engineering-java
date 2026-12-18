# 03 - Structured Output

| Question | Answer |
|---|---|
| **What** | Make the LLM return typed Java objects (records) instead of free text. |
| **Why** | Downstream code needs reliable data, not prose. Free text breaks parsers. |
| **When** | Extraction, classification, form filling, routing decisions. |
| **Where** | `ChatClient...call().entity(MyRecord.class)`. |
| **Who** | Your service consumes the record; the LLM fills it. |
| **Which** | Java `record`s + Bean Validation to reject bad output. |
| **How** | Spring AI appends a JSON schema to the prompt, then converts the reply. Always validate + retry. |

Files: `InvoiceExtractor`, `InvoiceData`, `OutputValidator`.
