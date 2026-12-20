package com.aiengineering.chat_memory.infrastructure.springai;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Role;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.infrastructure.memory.InMemoryConversationStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Spring AI's real {@code MessageWindowChatMemory}, running on this module's store. These tests pin down what Spring AI does, so a version upgrade that changes it is noticed. */
class SpringAiWindowMemoryTest {
    static final ConversationKey KEY = new ConversationKey("asha", "c1");

    InMemoryConversationStore store;
    SpringAiWindowMemory memory;

    @BeforeEach
    void setUp() {
        store = new InMemoryConversationStore();
        memory = new SpringAiWindowMemory(store);
    }

    private static List<Turn> pair(int n) { return List.of(Turn.user("q" + n), Turn.assistant("a" + n)); }

    @Test
    void rememberWritesThroughToTheStoreAndRecallReadsItBack() {
        assertThat(memory.recall(KEY, 4)).isEmpty();
        assertThat(memory.remember(KEY, 4, pair(1))).isEqualTo(2);
        assertThat(store.history(KEY)).containsExactly(Turn.user("q1"), Turn.assistant("a1"));
        assertThat(memory.recall(KEY, 4)).containsExactly(Turn.user("q1"), Turn.assistant("a1"));
    }

    @Test
    void addingBeyondTheWindowDeletesTheOldestMessagesFromTheStore() {
        memory.remember(KEY, 4, pair(1));
        memory.remember(KEY, 4, pair(2));
        assertThat(memory.remember(KEY, 4, pair(3))).isEqualTo(4);
        assertThat(store.history(KEY)).extracting(Turn::text).containsExactly("q2", "a2", "q3", "a3");
    }

    @Test
    void springAiAlsoMovesTheCutToAQuestionSoAnOddWindowKeepsOneMessageFewer() {
        memory.remember(KEY, 3, pair(1));
        memory.remember(KEY, 3, pair(2));
        assertThat(store.history(KEY)).extracting(Turn::text).as("3 of 4 would start with a1; Spring AI drops it too").containsExactly("q2", "a2");
        assertThat(memory.recall(KEY, 3).get(0).role()).isEqualTo(Role.USER);
    }

    @Test
    void recallNeverReturnsMoreThanTheWindowEvenForAHistoryWrittenByAnotherStrategy() {
        for (int i = 1; i <= 5; i++) store.append(KEY, pair(i));
        assertThat(memory.recall(KEY, 4)).extracting(Turn::text).containsExactly("q4", "a4", "q5", "a5");
        assertThat(store.history(KEY)).as("reading evicts nothing").hasSize(10);
    }

    @Test
    void conversationsOfTwoUsersStaySeparateThroughSpringAisSingleStringId() {
        memory.remember(KEY, 4, pair(1));
        assertThat(memory.recall(new ConversationKey("ravi", "c1"), 4)).isEmpty();
        assertThat(StoreBackedChatMemoryRepository.id(KEY)).isEqualTo("asha/c1");
        assertThat(StoreBackedChatMemoryRepository.key("asha/c1")).isEqualTo(KEY);
        assertThatThrownBy(() -> StoreBackedChatMemoryRepository.key("no-slash")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theRepositoryStoresOnlyUserAndAssistantMessagesAndRefusesToListEveryonesConversations() {
        var repo = new StoreBackedChatMemoryRepository(store);
        repo.saveAll("asha/c1", List.of(new SystemMessage("be brief"), new UserMessage("hello")));
        assertThat(store.history(KEY)).containsExactly(Turn.user("hello"));
        assertThat(repo.findByConversationId("asha/c1")).hasSize(1);
        repo.deleteByConversationId("asha/c1");
        assertThat(store.history(KEY)).isEmpty();
        assertThatThrownBy(repo::findConversationIds).isInstanceOf(UnsupportedOperationException.class);
    }
}
