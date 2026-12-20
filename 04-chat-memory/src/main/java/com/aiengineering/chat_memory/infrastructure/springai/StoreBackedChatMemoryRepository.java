package com.aiengineering.chat_memory.infrastructure.springai;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Role;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.port.ConversationStore;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.List;

/**
 * Spring AI's storage interface ({@link ChatMemoryRepository}), implemented on THIS module's {@link ConversationStore}.
 * <ul>
 *   <li><b>Why</b>: Spring AI's memory then reads and writes the same conversations as the other strategies (same table, same rows), so you
 *       can switch strategy mid-conversation and see what each one does to the same history.</li>
 *   <li><b>The method to notice</b>: {@link #saveAll}. Spring AI hands over the COMPLETE list it wants kept, and the repository replaces
 *       whatever was there. That is how eviction reaches the database: what the window dropped is simply not in the list any more.</li>
 *   <li><b>The id</b>: Spring AI knows one string per conversation; here it is {@code user/id}. A slash cannot occur in either part.</li>
 *   <li>Not a Spring bean: {@code SpringAiWindowMemory} creates it. Spring AI ships its own repositories (in-memory, JDBC, others) that you
 *       would use in an all-Spring-AI application.</li>
 * </ul>
 */
final class StoreBackedChatMemoryRepository implements ChatMemoryRepository {
    private final ConversationStore store;

    StoreBackedChatMemoryRepository(ConversationStore store) {
        this.store = store;
    }

    static String id(ConversationKey key) {
        return key.user() + "/" + key.id();
    }

    static ConversationKey key(String conversationId) {
        int slash = conversationId.indexOf('/');
        if (slash < 0) throw new IllegalStateException("Not a conversation id of this module: " + conversationId);   // a fault here, not bad input from the caller
        return new ConversationKey(conversationId.substring(0, slash), conversationId.substring(slash + 1));
    }

    static Message toMessage(Turn t) {
        return t.role() == Role.USER ? new UserMessage(t.text()) : new AssistantMessage(t.text());
    }

    /** Only user and assistant messages are stored here; Spring AI's memory may also hold system messages, which this module keeps out of the history. */
    static List<Turn> toTurns(List<Message> messages) {
        return messages.stream().filter(m -> m.getMessageType() == MessageType.USER || m.getMessageType() == MessageType.ASSISTANT)
                .map(m -> new Turn(m.getMessageType() == MessageType.USER ? Role.USER : Role.ASSISTANT, m.getText())).toList();
    }

    @Override
    public List<Message> findByConversationId(String conversationId) {
        return store.history(key(conversationId)).stream().map(StoreBackedChatMemoryRepository::toMessage).toList();
    }

    @Override
    public void saveAll(String conversationId, List<Message> messages) {
        store.replace(key(conversationId), toTurns(messages));
    }

    @Override
    public void deleteByConversationId(String conversationId) {
        store.delete(key(conversationId));
    }

    /** Listing every user's conversations is exactly what this module never offers, so this is not supported through Spring AI either. */
    @Override
    public List<String> findConversationIds() {
        throw new UnsupportedOperationException("Conversations are listed per user: use ConversationStore.conversations(user).");
    }
}
