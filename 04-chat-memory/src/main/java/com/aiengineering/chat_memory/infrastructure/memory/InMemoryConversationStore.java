package com.aiengineering.chat_memory.infrastructure.memory;

import com.aiengineering.chat_memory.domain.model.ConversationInfo;
import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.port.ConversationStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>Adapter</b>: conversations in a map inside this JVM. Active when {@code app.memory.store=memory}.
 * <ul>
 *   <li><b>Why it exists</b>: no database needed, so the module starts without Docker, and tests run in milliseconds.</li>
 *   <li><b>What you lose</b>: everything on restart, and with two instances of the app each has its own half of every conversation.
 *       That is why real chat memory lives in a shared store (see {@code JdbcConversationStore}).</li>
 *   <li><b>How it stays consistent</b>: {@link ConcurrentHashMap#compute} runs one writer at a time per conversation, and readers get a copy.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "app.memory.store", havingValue = "memory")
public class InMemoryConversationStore implements ConversationStore {
    private final Map<ConversationKey, List<Turn>> conversations = new ConcurrentHashMap<>();

    @Override
    public List<Turn> history(ConversationKey key) {
        return conversations.getOrDefault(key, List.of());
    }

    @Override
    public void append(ConversationKey key, List<Turn> turns) {
        conversations.compute(key, (k, old) -> {
            List<Turn> next = new ArrayList<>(old == null ? List.of() : old);
            next.addAll(turns);
            return List.copyOf(next);
        });
    }

    @Override
    public void replace(ConversationKey key, List<Turn> turns) {
        if (turns.isEmpty()) conversations.remove(key);
        else conversations.put(key, List.copyOf(turns));
    }

    @Override
    public int delete(ConversationKey key) {
        List<Turn> removed = conversations.remove(key);
        return removed == null ? 0 : removed.size();
    }

    @Override
    public List<ConversationInfo> conversations(String user) {
        return conversations.entrySet().stream().filter(e -> e.getKey().user().equals(user))
                .map(e -> new ConversationInfo(e.getKey().id(), e.getValue().size()))
                .sorted(Comparator.comparing(ConversationInfo::conversationId)).toList();
    }

    @Override
    public String kind() {
        return "memory";
    }
}
