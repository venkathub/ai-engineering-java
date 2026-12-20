/**
 * <b>Infrastructure</b>: adapters that implement the domain ports. {@code vectorstore} keeps chunks in pgvector or in memory, both through
 * Spring AI's {@code VectorStore}; {@code llm} hands the prompt to the shared {@code LlmChat} (module {@code 00-llm-engines});
 * {@code tika} reads uploaded files; {@code springai} runs Spring AI's own question-answer advisor. Never imports {@code api} or {@code application}.
 */
package com.aiengineering.rag_basics.infrastructure;
