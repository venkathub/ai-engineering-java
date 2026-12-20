package com.aiengineering.chat_memory.domain.port;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Selection;
import com.aiengineering.chat_memory.domain.model.Turn;

import java.util.List;

/**
 * <b>Port</b>: a memory that manages itself: you hand it turns and ask for them back, and IT decides what survives.
 * The adapter is Spring AI's {@code MessageWindowChatMemory}. Compare with {@link ConversationStore} plus {@link HistoryTrimmer}, where
 * storing and trimming are two separate decisions made by this module.
 */
public interface ManagedMemory {
    /** What the memory would send for this conversation, and how many of its stored messages that leaves out. */
    Selection recall(ConversationKey key, int window);

    /** Adds the turns; the memory may evict older ones. Returns how many messages it holds afterwards. */
    int remember(ConversationKey key, int window, List<Turn> turns);
}
