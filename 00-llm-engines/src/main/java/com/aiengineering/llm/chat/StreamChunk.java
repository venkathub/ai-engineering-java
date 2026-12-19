package com.aiengineering.llm.chat;

/** One piece of a streamed answer: either a text piece, or (last) the provider's real token usage. */
public sealed interface StreamChunk {
    record Text(String text) implements StreamChunk {}
    record Usage(long in, long out) implements StreamChunk {}
    /** Why the stream ended (end_turn, max_tokens, refusal ...). Sent only when the caller asked for a schema, where it decides whether the JSON can be trusted. */
    record Stop(String reason) implements StreamChunk {}
}
