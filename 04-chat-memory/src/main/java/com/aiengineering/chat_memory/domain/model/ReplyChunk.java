package com.aiengineering.chat_memory.domain.model;

/** One piece of a streamed answer: text as the model writes it, then exactly one {@link Done} carrying the whole reply. */
public sealed interface ReplyChunk {
    record Text(String text) implements ReplyChunk {}
    record Done(Reply reply) implements ReplyChunk {}
}
