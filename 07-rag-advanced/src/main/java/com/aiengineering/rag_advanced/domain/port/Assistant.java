package com.aiengineering.rag_advanced.domain.port;

import com.aiengineering.rag_advanced.domain.model.GroundedPrompt;
import com.aiengineering.rag_advanced.domain.model.Reply;

/**
 * <b>Port</b>: the chat model, seen from this module. It knows nothing about documents: it answers from the text of this one call.
 * Everything called "retrieval-augmented" happens before this method, in what is put into the prompt.
 */
public interface Assistant {
    Reply reply(GroundedPrompt prompt);
}
