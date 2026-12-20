package com.aiengineering.chat_memory.infrastructure;

import com.aiengineering.chat_memory.domain.model.ConversationInfo;
import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.port.ConversationStore;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What every {@link ConversationStore} must do, whatever it is built on. The in-memory and the JDBC store both run these same tests,
 * which is what lets the use cases swap one for the other.
 */
abstract class ConversationStoreContract {
    static final ConversationKey ASHA = new ConversationKey("asha", "c1");
    static final ConversationKey RAVI = new ConversationKey("ravi", "c1");

    abstract ConversationStore store();

    @Test
    void anUnknownConversationIsEmpty() {
        assertThat(store().history(ASHA)).isEmpty();
        assertThat(store().conversations("asha")).isEmpty();
        assertThat(store().delete(ASHA)).isZero();
    }

    @Test
    void turnsComeBackInTheOrderTheyWereAppended() {
        store().append(ASHA, List.of(Turn.user("q1"), Turn.assistant("a1")));
        store().append(ASHA, List.of(Turn.user("q2"), Turn.assistant("a2")));
        assertThat(store().history(ASHA)).containsExactly(Turn.user("q1"), Turn.assistant("a1"), Turn.user("q2"), Turn.assistant("a2"));
    }

    @Test
    void theSameIdUnderAnotherUserIsASeparateConversation() {
        store().append(ASHA, List.of(Turn.user("asha's secret"), Turn.assistant("ok")));
        store().append(RAVI, List.of(Turn.user("ravi's note"), Turn.assistant("ok")));
        assertThat(store().history(RAVI)).extracting(Turn::text).containsExactly("ravi's note", "ok");
        assertThat(store().delete(RAVI)).isEqualTo(2);
        assertThat(store().history(ASHA)).hasSize(2);
        assertThat(store().history(RAVI)).isEmpty();
    }

    @Test
    void conversationsListsOnlyThatUsersIdsSortedWithTheirSizes() {
        store().append(new ConversationKey("asha", "b"), List.of(Turn.user("q"), Turn.assistant("a")));
        store().append(new ConversationKey("asha", "a"), List.of(Turn.user("q"), Turn.assistant("a"), Turn.user("q"), Turn.assistant("a")));
        store().append(RAVI, List.of(Turn.user("q"), Turn.assistant("a")));
        assertThat(store().conversations("asha")).containsExactly(new ConversationInfo("a", 4), new ConversationInfo("b", 2));
    }

    @Test
    void textIsStoredExactlyIncludingQuotesNewlinesAndSqlLookingContent() {
        String nasty = "it's \"quoted\"\nline 2; drop table chat_memory_turn; -- \u0ba4\u0bae\u0bbf\u0bb4\u0bcd \ud83d\ude42";
        store().append(ASHA, List.of(Turn.user(nasty), Turn.assistant("x".repeat(4000))));
        assertThat(store().history(ASHA).get(0).text()).isEqualTo(nasty);
        assertThat(store().history(ASHA).get(1).text()).hasSize(4000);
    }

    @Test
    void theHistoryAReaderHoldsDoesNotChangeUnderIt() {
        store().append(ASHA, List.of(Turn.user("q1"), Turn.assistant("a1")));
        List<Turn> before = store().history(ASHA);
        store().append(ASHA, List.of(Turn.user("q2"), Turn.assistant("a2")));
        assertThat(before).hasSize(2);
    }

    @Test
    void replaceSwapsTheWholeHistoryOfThatConversationOnly() {
        store().append(ASHA, List.of(Turn.user("q1"), Turn.assistant("a1"), Turn.user("q2"), Turn.assistant("a2")));
        store().append(RAVI, List.of(Turn.user("ravi's note"), Turn.assistant("ok")));
        store().replace(ASHA, List.of(Turn.user("q2"), Turn.assistant("a2")));
        assertThat(store().history(ASHA)).containsExactly(Turn.user("q2"), Turn.assistant("a2"));
        assertThat(store().history(RAVI)).hasSize(2);
        store().append(ASHA, List.of(Turn.user("q3"), Turn.assistant("a3")));
        assertThat(store().history(ASHA)).extracting(Turn::text).as("later turns still come after the replaced ones").containsExactly("q2", "a2", "q3", "a3");
    }

    @Test
    void replacingWithNothingRemovesTheConversation() {
        store().append(ASHA, List.of(Turn.user("q1"), Turn.assistant("a1")));
        store().replace(ASHA, List.of());
        assertThat(store().history(ASHA)).isEmpty();
        assertThat(store().conversations("asha")).isEmpty();
    }
}
