package com.aiengineering.chat_memory.infrastructure.springai;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Role;
import com.aiengineering.chat_memory.domain.model.Selection;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.port.ConversationStore;
import com.aiengineering.chat_memory.domain.port.ManagedMemory;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * <b>Adapter</b>: Spring AI's own chat memory, {@link MessageWindowChatMemory}, behind this module's {@link ManagedMemory} port.
 * <ul>
 *   <li><b>What Spring AI gives you</b>: {@link ChatMemory} with two calls that matter, {@code get(conversationId)} and
 *       {@code add(conversationId, messages)}. Its {@code MessageChatMemoryAdvisor} does nothing more than call {@code get} before the model
 *       call and {@code add} after it; this class makes the same two calls by hand, so you see them as steps in the API journal.
 *       (The advisor itself needs Spring AI's {@code ChatClient}, and model calls live in {@code 00-llm-engines}, not in this module.)</li>
 *   <li><b>The difference to see</b>: {@code add} keeps only the newest {@code maxMessages} and hands that list to the repository to SAVE.
 *       Older messages are deleted from the store. The other strategies here never delete: they keep everything and trim what is sent.
 *       Evicting keeps the table small; keeping lets you widen the window later, summarise old turns, audit or export a conversation.</li>
 *   <li><b>The same rule as this module's window</b>: Spring AI 2.1.1 also moves the cut forward to a user message, so its window never
 *       starts with an answer either (an odd size keeps one message fewer). {@link #recall} applies the rule once more, because a history
 *       written by another strategy can be longer than this window and has not been through Spring AI's cut yet.</li>
 *   <li><b>Why a new memory object per call</b>: the window size is fixed when it is built, and here each request may choose its own. Building
 *       one is cheap: it holds only the repository and a number.</li>
 * </ul>
 */
@Component
public class SpringAiWindowMemory implements ManagedMemory {
    private final StoreBackedChatMemoryRepository repository;

    public SpringAiWindowMemory(ConversationStore store) {
        this.repository = new StoreBackedChatMemoryRepository(store);
    }

    private ChatMemory memory(int window) {
        return MessageWindowChatMemory.builder().chatMemoryRepository(repository).maxMessages(window).build();
    }

    @Override
    public Selection recall(ConversationKey key, int window) {
        List<Turn> turns = StoreBackedChatMemoryRepository.toTurns(memory(window).get(StoreBackedChatMemoryRepository.id(key)));
        int from = Math.max(0, turns.size() - window);   // a history written by another strategy can be longer than this window
        while (from < turns.size() && turns.get(from).role() == Role.ASSISTANT) from++;
        return new Selection(turns.subList(from, turns.size()), from);
    }

    @Override
    public int remember(ConversationKey key, int window, List<Turn> turns) {
        String id = StoreBackedChatMemoryRepository.id(key);
        ChatMemory memory = memory(window);
        memory.add(id, turns.stream().map(StoreBackedChatMemoryRepository::toMessage).toList());
        return memory.get(id).size();
    }
}
