package com.aiengineering.llm_fundamentals.domain.model;

/** One piece of a streamed answer: either a text piece, or (last) the provider's real token usage. */
public sealed interface StreamChunk {
    record Text(String text) implements StreamChunk {}
    record Usage(long in, long out) implements StreamChunk {}
}
