package com.aiengineering.chat_memory.domain.port;

import com.aiengineering.chat_memory.domain.model.Reply;
import com.aiengineering.chat_memory.domain.model.Turn;

import java.util.List;

/**
 * <b>Port</b>: the model, seen from this module. It is stateless: it knows only the {@code system} text and the {@code messages} of THIS call.
 * Everything called "memory" happens before this method, in the choice of which messages to pass.
 */
public interface Assistant {
    /** @param messages oldest first; the last one is the new user message */
    Reply reply(String system, List<Turn> messages);
}
