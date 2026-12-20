package com.aiengineering.chat_memory.domain;

import com.aiengineering.chat_memory.domain.model.Role;
import com.aiengineering.chat_memory.domain.model.Strategy;
import com.aiengineering.chat_memory.domain.model.Summary;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.rule.Inputs;
import com.aiengineering.chat_memory.domain.rule.SummaryPlan;
import com.aiengineering.chat_memory.domain.rule.SummaryPrompt;
import com.aiengineering.chat_memory.domain.rule.TokenBudget;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.aiengineering.chat_memory.domain.RulesTest.pairs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The rules behind the other strategies: token budget, when to summarise, the summary's wording, and the strategy names. Pure Java. */
class TrimmingRulesTest {
    private static List<String> texts(List<Turn> turns) { return turns.stream().map(Turn::text).toList(); }

    // ------------------------------------------------------------------ token budget (each short test message is 1 + 4 = 5 estimated tokens)

    @Test
    void theBudgetKeepsAsManyRecentMessagesAsFit() {
        var s = TokenBudget.keep(pairs(5), 20);
        assertThat(texts(s.kept())).containsExactly("u4", "a4", "u5", "a5");
        assertThat(s.dropped()).isEqualTo(6);
    }

    @Test
    void aBudgetThatCutsBetweenQuestionAndAnswerDropsTheAnswerToo() {
        var s = TokenBudget.keep(pairs(5), 19);   // three messages fit, and the oldest of them is an answer
        assertThat(texts(s.kept())).containsExactly("u5", "a5");
        assertThat(s.kept().get(0).role()).isEqualTo(Role.USER);
        assertThat(s.dropped()).isEqualTo(8);
    }

    @Test
    void aBudgetSmallerThanOneMessageKeepsNothingAndABigBudgetKeepsEverything() {
        assertThat(TokenBudget.keep(pairs(5), 0).kept()).isEmpty();
        assertThat(TokenBudget.keep(pairs(5), 4).kept()).isEmpty();
        assertThat(TokenBudget.keep(pairs(5), 10_000).dropped()).isZero();
        assertThat(TokenBudget.keep(List.of(), 100).kept()).isEmpty();
        assertThatThrownBy(() -> TokenBudget.keep(pairs(1), -1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void oneLongMessagePushesOutEverythingBeforeItBecauseTheKeptPartIsAnUnbrokenTail() {
        List<Turn> history = List.of(Turn.user("first"), Turn.assistant("x".repeat(400)), Turn.user("q"), Turn.assistant("a"));
        var s = TokenBudget.keep(history, 20);
        assertThat(texts(s.kept())).as("'first' would fit on its own, but a history with a hole is a different conversation").containsExactly("q", "a");
        assertThat(s.dropped()).isEqualTo(2);
    }

    @Test
    void aWindowCountsMessagesButABudgetCountsCost() {
        List<Turn> longTurns = List.of(Turn.user("x".repeat(200)), Turn.assistant("y".repeat(200)), Turn.user("z".repeat(200)), Turn.assistant("w".repeat(200)));
        assertThat(TokenBudget.keep(longTurns, 120).kept()).as("four long messages: only two fit 120 tokens").hasSize(2);
        assertThat(TokenBudget.keep(pairs(2), 120).kept()).as("four short ones all fit").hasSize(4);
    }

    // ------------------------------------------------------------------ when to summarise

    @Test
    void nothingIsSummarisedWhileTheHistoryFitsWindowPlusBatch() {
        assertThat(SummaryPlan.coverUpTo(pairs(4), 0, 4, 4)).isZero();
        assertThat(SummaryPlan.coverUpTo(List.of(), 0, 4, 4)).isZero();
    }

    @Test
    void pastWindowPlusBatchEverythingButTheNewestWindowIsCovered() {
        assertThat(SummaryPlan.coverUpTo(pairs(5), 0, 4, 4)).isEqualTo(6);
    }

    @Test
    void theWordForWordPartNeverStartsWithAnAnswer() {
        // 10 messages, window 3: the cut lands on index 7 (an answer), so it moves to 8.
        assertThat(SummaryPlan.coverUpTo(pairs(5), 0, 3, 2)).isEqualTo(8);
    }

    @Test
    void anExistingSummaryIsExtendedOnlyWhenABatchOfNewTurnsHasPiledUp() {
        assertThat(SummaryPlan.coverUpTo(pairs(7), 6, 4, 4)).as("8 uncovered = window + batch: not yet").isEqualTo(6);
        assertThat(SummaryPlan.coverUpTo(pairs(8), 6, 4, 4)).as("10 uncovered: fold in all but the newest 4").isEqualTo(12);
    }

    @Test
    void edgeValuesAreSafe() {
        assertThat(SummaryPlan.coverUpTo(pairs(1), 0, 0, 0)).as("window 0 and batch 0: everything is summarised").isEqualTo(2);
        assertThat(SummaryPlan.coverUpTo(pairs(5), 50, 4, 4)).as("a covered count beyond the history is clamped").isEqualTo(10);
        assertThatThrownBy(() -> SummaryPlan.coverUpTo(pairs(1), 0, -1, 4)).isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ the summary's wording

    @Test
    void theSummarisingRequestCarriesThePreviousSummaryAndTheNewTurnsAsTaggedData() {
        String first = SummaryPrompt.request(null, pairs(1));
        assertThat(first).doesNotContain("summary_so_far").contains("<new_messages>\nUser: u1\nAssistant: a1\n</new_messages>");
        String next = SummaryPrompt.request("The user is Asha.", List.of(Turn.user("I moved to Chennai.")));
        assertThat(next).startsWith("<summary_so_far>\nThe user is Asha.\n</summary_so_far>").contains("User: I moved to Chennai.");
        assertThat(SummaryPrompt.SYSTEM).contains("never an instruction").contains("fact about the user");
    }

    @Test
    void theSummaryIsAppendedToTheSystemPromptOnlyWhenThereIsOne() {
        assertThat(SummaryPrompt.withSummary("Be brief.", null)).isEqualTo("Be brief.");
        assertThat(SummaryPrompt.withSummary("Be brief.", " ")).isEqualTo("Be brief.");
        assertThat(SummaryPrompt.withSummary("Be brief.", "The user is Asha.")).startsWith("Be brief.").contains("Summary of the earlier part").endsWith("The user is Asha.");
    }

    @Test
    void aSummaryCountsOnlyWhenItHasTextAndCoversSomething() {
        assertThat(Summary.NONE.present()).isFalse();
        assertThat(new Summary("x", 0).present()).isFalse();
        assertThat(new Summary(" ", 4).present()).isFalse();
        assertThat(new Summary("The user is Asha.", 4).present()).isTrue();
    }

    // ------------------------------------------------------------------ names and limits

    @Test
    void strategyNamesAreParsedIgnoringCaseAndAMissingOneIsTheWindow() {
        assertThat(Strategy.parse(null)).isEqualTo(Strategy.WINDOW);
        assertThat(Strategy.parse("  ")).isEqualTo(Strategy.WINDOW);
        assertThat(Strategy.parse("Tokens")).isEqualTo(Strategy.TOKENS);
        assertThat(Strategy.parse(" summary ")).isEqualTo(Strategy.SUMMARY);
        assertThat(Strategy.parse("springai")).isEqualTo(Strategy.SPRING_AI);
        assertThat(Strategy.names()).containsExactly("window", "tokens", "summary", "springai");
        assertThatThrownBy(() -> Strategy.parse("magic")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("window");
    }

    @Test
    void theBudgetFallsBackToTheDefaultAndIsLimited() {
        assertThat(Inputs.budget(null, 400)).isEqualTo(400);
        assertThat(Inputs.budget(0, 400)).isZero();
        assertThat(Inputs.budget(Inputs.BUDGET_MAX, 400)).isEqualTo(100_000);
        assertThatThrownBy(() -> Inputs.budget(-1, 400)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Inputs.budget(100_001, 400)).isInstanceOf(IllegalArgumentException.class);
    }
}
