package com.aiengineering.chat_memory.domain.port;

import com.aiengineering.chat_memory.domain.model.ConversationInfo;
import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Turn;

import java.util.List;

/**
 * <b>Port</b>: where conversations are kept. The use cases do not know whether that is a map in this JVM or a Postgres table.
 * <ul>
 *   <li><b>What</b>: append-only history per {@link ConversationKey}. Nothing here trims: trimming decides what to SEND, not what to keep.</li>
 *   <li><b>Why {@link #append} takes a list</b>: a turn is the user message plus the answer. Saving both in one call means a failed model call
 *       can never leave a question without its answer in the history.</li>
 *   <li><b>Which</b>: {@code InMemoryConversationStore} (lost on restart) or {@code JdbcConversationStore} (survives it); chosen by {@code app.memory.store}.</li>
 * </ul>
 */
public interface ConversationStore {
    /** All turns of this conversation, oldest first. Empty when it does not exist. */
    List<Turn> history(ConversationKey key);

    /** Adds these turns at the end, together or not at all. */
    void append(ConversationKey key, List<Turn> turns);

    /** Swaps the whole history for these turns, together or not at all. Only a self-managing memory (Spring AI's, which evicts) needs this. */
    void replace(ConversationKey key, List<Turn> turns);

    /** Forgets the conversation. Returns how many turns were removed (0 when there were none). */
    int delete(ConversationKey key);

    /** This user's conversations only, by id. */
    List<ConversationInfo> conversations(String user);

    /** Short name for results and the page: "memory" or "jdbc". */
    String kind();
}
