package com.aiengineering.chat_memory.domain;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Role;
import com.aiengineering.chat_memory.domain.model.Selection;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.rule.Inputs;
import com.aiengineering.chat_memory.domain.rule.SlidingWindow;
import com.aiengineering.chat_memory.domain.rule.TokenEstimate;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The pure rules: the window, the token estimate, the input limits and the conversation key. No Spring, no store, no model. */
public class RulesTest {
    /** u1 a1 u2 a2 ... : {@code pairs} question-and-answer pairs. */
    public static List<Turn> pairs(int pairs) {
        List<Turn> out = new ArrayList<>();
        for (int i = 1; i <= pairs; i++) {
            out.add(Turn.user("u" + i));
            out.add(Turn.assistant("a" + i));
        }
        return out;
    }

    private static List<String> texts(Selection s) { return s.kept().stream().map(Turn::text).toList(); }

    // ------------------------------------------------------------------ sliding window

    @Test
    void aHistoryShorterThanTheWindowIsKeptWhole() {
        var s = SlidingWindow.keep(pairs(2), 20);
        assertThat(texts(s)).containsExactly("u1", "a1", "u2", "a2");
        assertThat(s.dropped()).isZero();
    }

    @Test
    void anEvenWindowKeepsTheMostRecentPairs() {
        var s = SlidingWindow.keep(pairs(5), 4);
        assertThat(texts(s)).containsExactly("u4", "a4", "u5", "a5");
        assertThat(s.dropped()).isEqualTo(6);
    }

    @Test
    void aWindowNeverStartsWithAnAssistantMessage() {
        // The cut for 3 lands on a4: an answer whose question is gone. It is dropped too, so 2 messages remain.
        var s = SlidingWindow.keep(pairs(5), 3);
        assertThat(texts(s)).containsExactly("u5", "a5");
        assertThat(s.kept().get(0).role()).isEqualTo(Role.USER);
        assertThat(s.dropped()).isEqualTo(8);
    }

    @Test
    void aWindowOfOneKeepsNothingBecauseTheLastStoredMessageIsAnAnswer() {
        var s = SlidingWindow.keep(pairs(3), 1);
        assertThat(s.kept()).isEmpty();
        assertThat(s.dropped()).isEqualTo(6);
    }

    @Test
    void aWindowOfZeroSendsNoHistoryAndAnEmptyHistoryIsFine() {
        assertThat(SlidingWindow.keep(pairs(3), 0).kept()).isEmpty();
        assertThat(SlidingWindow.keep(pairs(3), 0).dropped()).isEqualTo(6);
        assertThat(SlidingWindow.keep(List.of(), 20)).isEqualTo(new Selection(List.of(), 0));
    }

    @Test
    void keptPlusDroppedIsAlwaysTheWholeHistoryAndOrderIsPreserved() {
        List<Turn> history = pairs(7);
        for (int limit = 0; limit <= 16; limit++) {
            var s = SlidingWindow.keep(history, limit);
            assertThat(s.kept().size() + s.dropped()).as("limit " + limit).isEqualTo(history.size());
            assertThat(s.kept()).as("limit " + limit).isEqualTo(history.subList(s.dropped(), history.size()));
            assertThat(s.kept().size()).isLessThanOrEqualTo(limit);
        }
    }

    @Test
    void aNegativeWindowIsRejected() {
        assertThatThrownBy(() -> SlidingWindow.keep(pairs(1), -1)).isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ token estimate

    @Test
    void theEstimateIsAboutFourCharactersPerTokenRoundedUp() {
        assertThat(TokenEstimate.of((String) null)).isZero();
        assertThat(TokenEstimate.of("")).isZero();
        assertThat(TokenEstimate.of("abcd")).isEqualTo(1);
        assertThat(TokenEstimate.of("abcde")).isEqualTo(2);
    }

    @Test
    void everyMessageAddsFramingAndTheSystemPromptCounts() {
        List<Turn> two = List.of(Turn.user("abcd"), Turn.assistant("abcdefgh"));
        assertThat(TokenEstimate.of(two)).isEqualTo(1 + 4 + 2 + 4);
        assertThat(TokenEstimate.of("abcd", two)).isEqualTo(1 + 11);
        assertThat(TokenEstimate.of(pairs(10))).isGreaterThan(TokenEstimate.of(pairs(5)));
    }

    // ------------------------------------------------------------------ inputs

    @Test
    void aMessageMustBeOneToFourThousandCharacters() {
        assertThat(Inputs.message("hi")).isEqualTo("hi");
        assertThat(Inputs.message("x".repeat(Inputs.MESSAGE_MAX))).hasSize(Inputs.MESSAGE_MAX);
        for (String bad : new String[]{null, "", "   ", "x".repeat(Inputs.MESSAGE_MAX + 1)}) {
            assertThatThrownBy(() -> Inputs.message(bad)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void theWindowFallsBackToTheDefaultAndIsLimited() {
        assertThat(Inputs.window(null, 20)).isEqualTo(20);
        assertThat(Inputs.window(0, 20)).isZero();
        assertThat(Inputs.window(100, 20)).isEqualTo(100);
        assertThatThrownBy(() -> Inputs.window(-1, 20)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Inputs.window(101, 20)).isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ conversation key

    @Test
    void aMissingUserIsTheSharedLabUser() {
        assertThat(ConversationKey.of(null, "demo-1")).isEqualTo(new ConversationKey("anonymous", "demo-1"));
        assertThat(ConversationKey.of("  ", "demo-1").user()).isEqualTo("anonymous");
        assertThat(ConversationKey.of(" asha ", "demo-1").user()).isEqualTo("asha");
    }

    @Test
    void theSameIdForTwoUsersIsTwoDifferentKeys() {
        assertThat(ConversationKey.of("asha", "demo-1")).isNotEqualTo(ConversationKey.of("ravi", "demo-1"));
    }

    @Test
    void idsThatAreUnsafeInAUrlALogLineOrSqlAreRejected() {
        for (String bad : new String[]{null, "", "a b", "a/b", "a;drop table", "x".repeat(65), "naïve", "a\nb"}) {
            assertThatThrownBy(() -> ConversationKey.of("asha", bad)).as(String.valueOf(bad)).isInstanceOf(IllegalArgumentException.class);
            if (bad != null && !bad.isBlank()) assertThatThrownBy(() -> ConversationKey.of(bad, "demo-1")).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(ConversationKey.of("a.b_c-1", "3f2b6c1e-7a54-4d0e-9a53-0c1f6f0e2b11").id()).hasSize(36);
    }
}
