package com.aiengineering.chat_memory.domain.port;

import com.aiengineering.chat_memory.domain.model.Reply;
import com.aiengineering.chat_memory.domain.model.ReplyChunk;
import com.aiengineering.chat_memory.domain.model.Turn;

import reactor.core.publisher.Flux;

import java.util.List;

/**
 * <b>Port</b>: the model, seen from this module. It is stateless: it knows only the {@code system} text and the {@code messages} of THIS call.
 * Everything called "memory" happens before this method, in the choice of which messages to pass.
 */
public interface Assistant {
    /** @param messages oldest first; the last one is the new user message */
    Reply reply(String system, List<Turn> messages);

    /** The same call, streamed: text pieces as they are written, then one {@link ReplyChunk.Done} with the whole reply. A failure ends the Flux with an error. */
    Flux<ReplyChunk> stream(String system, List<Turn> messages);
}
