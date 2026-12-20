package com.aiengineering.chat_memory.domain.port;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Summary;

/**
 * <b>Port</b>: where the running summary of each conversation is kept (summary strategy). One summary per conversation; saving replaces it.
 * Kept next to the messages, in the same kind of store, so a restart loses both or neither.
 */
public interface SummaryStore {
    /** {@link Summary#NONE} when the conversation has none. */
    Summary find(ConversationKey key);

    void save(ConversationKey key, Summary summary);

    void delete(ConversationKey key);
}
