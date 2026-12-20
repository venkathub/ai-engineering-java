/**
 * <b>Infrastructure</b>: adapters that implement the domain ports. {@code memory} and {@code jdbc} are the two stores (messages and summaries);
 * {@code springai} puts Spring AI's own chat memory on top of the same store; {@code llm} hands the
 * message list to the shared {@code LlmChat} (module {@code 00-llm-engines}). Never imports {@code api} or {@code application}.
 */
package com.aiengineering.chat_memory.infrastructure;
