package com.aiengineering.llm_fundamentals.domain.port;

/** <b>Port</b>: a free, exact token count for a text, with the provider's own tokenizer. */
public interface TokenCounter {
    long count(String system, String text);
}
