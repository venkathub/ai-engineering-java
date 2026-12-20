package com.aiengineering.chat_memory.infrastructure.memory;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Summary;
import com.aiengineering.chat_memory.domain.port.SummaryStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** <b>Adapter</b>: summaries in a map inside this JVM, the partner of {@link InMemoryConversationStore}. Lost on restart, like the messages. */
@Component
@ConditionalOnProperty(name = "app.memory.store", havingValue = "memory")
public class InMemorySummaryStore implements SummaryStore {
    private final Map<ConversationKey, Summary> summaries = new ConcurrentHashMap<>();

    @Override
    public Summary find(ConversationKey key) {
        return summaries.getOrDefault(key, Summary.NONE);
    }

    @Override
    public void save(ConversationKey key, Summary summary) {
        summaries.put(key, summary);
    }

    @Override
    public void delete(ConversationKey key) {
        summaries.remove(key);
    }
}
