package com.aiengineering.chat_memory.application;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Role;
import com.aiengineering.chat_memory.domain.model.StrategyView;
import com.aiengineering.chat_memory.domain.model.Summary;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.model.Usage;
import com.aiengineering.chat_memory.infrastructure.memory.InMemoryConversationStore;
import com.aiengineering.chat_memory.infrastructure.memory.InMemorySummaryStore;
import com.aiengineering.chat_memory.support.ScriptedAssistant;
import com.aiengineering.chat_memory.support.Wiring;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The strategies beyond the plain window, through the real service: token budget, summary, Spring AI's memory, and the comparison. No Spring context, no network. */
class StrategiesTest {
    static final ConversationKey KEY = new ConversationKey("asha", "c1");

    FailingStore store;
    InMemorySummaryStore summaries;
    ScriptedAssistant model;
    ChatService chat;

    @BeforeEach
    void setUp() {
        store = new FailingStore();
        summaries = new InMemorySummaryStore();
        model = new ScriptedAssistant();
        chat = Wiring.chat(store, summaries, model, 4);   // default window 4, budget 400, summary batch 4
    }

    /** Sends q1..qN with the given strategy. */
    private void turns(int from, int to, String strategy) {
        for (int i = from; i <= to; i++) chat.send("asha", "c1", "q" + i, true, strategy, null, null);
    }

    // ------------------------------------------------------------------ tokens

    @Test
    void theTokenStrategySendsWhatFitsTheBudgetAndKeepsEverythingStored() {
        turns(1, 5, "tokens");
        // Each stored message is short: "q1" is 1 token + 4 framing = 5, "answer 1" is 2 + 4 = 6. A budget of 22 fits the last two pairs.
        var r = chat.send("asha", "c1", "q6", true, "tokens", null, 22);
        assertThat(model.lastTexts()).containsExactly("q4", "answer 4", "q5", "answer 5", "q6");
        assertThat(r.strategy()).isEqualTo("tokens");
        assertThat(r.budget()).isEqualTo(22);
        assertThat(r.historySent()).isEqualTo(4);
        assertThat(r.historyDropped()).isEqualTo(6);
        assertThat(r.storedMessages()).isEqualTo(12);
        assertThat(r.summary()).isNull();
    }

    @Test
    void theDefaultBudgetAppliesWhenTheRequestGivesNone() {
        turns(1, 3, "tokens");
        assertThat(model.lastTexts()).as("400 tokens hold this whole short history").hasSize(5);
        assertThat(chat.settings().defaultBudget()).isEqualTo(400);
    }

    // ------------------------------------------------------------------ summary

    @Test
    void whileTheHistoryIsShortTheSummaryStrategyBehavesLikeSendingEverything() {
        turns(1, 5, "summary");
        assertThat(model.summaryRequests).isEmpty();
        assertThat(model.lastTexts()).hasSize(9);
        assertThat(model.lastSystem()).isEqualTo(Wiring.SYSTEM);
    }

    @Test
    void pastWindowPlusBatchOldTurnsAreFoldedIntoASummaryBeforeTheChatCall() {
        turns(1, 5, "summary");
        var r = chat.send("asha", "c1", "q6", true, "summary", null, null);

        assertThat(model.summaryRequests).as("one extra model call").hasSize(1);
        assertThat(model.summaryRequests.get(0)).contains("User: q1").contains("Assistant: answer 3").doesNotContain("q4").doesNotContain("summary_so_far");
        assertThat(model.lastTexts()).as("the newest window travels word for word").containsExactly("q4", "answer 4", "q5", "answer 5", "q6");
        assertThat(model.lastSystem()).as("the summary travels in the system prompt").startsWith(Wiring.SYSTEM).endsWith("summary 1");

        assertThat(r.summary()).isEqualTo("summary 1");
        assertThat(r.summarisedMessages()).isEqualTo(6);
        assertThat(r.summaryUsage()).isEqualTo(new Usage(200, 40));
        assertThat(r.historySent()).isEqualTo(4);
        assertThat(r.historyDropped()).isEqualTo(6);
        assertThat(r.storedMessages()).as("the store still holds every message").isEqualTo(12);
        assertThat(summaries.find(KEY)).isEqualTo(new Summary("summary 1", 6));
    }

    @Test
    void theSummaryIsReusedUntilAnotherBatchHasPiledUpThenExtendedFromThePreviousOne() {
        turns(1, 6, "summary");
        var r7 = chat.send("asha", "c1", "q7", true, "summary", null, null);
        assertThat(model.summaryRequests).as("turn 7 reuses the stored summary: no extra call").hasSize(1);
        assertThat(r7.summaryUsage()).isEqualTo(Usage.NONE);
        assertThat(r7.summary()).isEqualTo("summary 1");
        assertThat(r7.historySent()).isEqualTo(6);

        turns(8, 9, "summary");
        assertThat(model.summaryRequests).as("turn 9: ten uncovered messages, so a second summarising call").hasSize(2);
        assertThat(model.summaryRequests.get(1)).startsWith("<summary_so_far>\nsummary 1").contains("User: q4").contains("Assistant: answer 6").doesNotContain("q7");
        assertThat(model.lastTexts()).containsExactly("q7", "answer 7", "q8", "answer 8", "q9");
        assertThat(model.lastSystem()).endsWith("summary 2");
        assertThat(summaries.find(KEY).coveredMessages()).isEqualTo(12);
    }

    @Test
    void previewNeverCallsTheModelAndSaysWhenASummaryIsDue() {
        turns(1, 5, "window");
        var p = chat.preview("asha", "c1", "q6", true, "summary", null, null);
        assertThat(model.summaryRequests).isEmpty();
        assertThat(p.summaryDue()).isTrue();
        assertThat(p.summary()).isNull();
        assertThat(p.historySent()).as("until the summary exists, everything uncovered would travel").isEqualTo(10);

        chat.send("asha", "c1", "q6", true, "summary", null, null);
        var after = chat.preview("asha", "c1", "q7", true, "summary", null, null);
        assertThat(after.summaryDue()).isFalse();
        assertThat(after.summary()).isEqualTo("summary 1");
        assertThat(after.system()).endsWith("summary 1");
        assertThat(after.summarisedMessages()).isEqualTo(6);
    }

    @Test
    void aFailedSummarisingCallFailsTheTurnAndSavesNothing() {
        turns(1, 5, "window");
        model.summaryFailure = new IllegalStateException("provider is down");
        assertThatThrownBy(() -> chat.send("asha", "c1", "q6", true, "summary", null, null)).hasMessage("provider is down");
        assertThat(store.history(KEY)).hasSize(10);
        assertThat(summaries.find(KEY)).isEqualTo(Summary.NONE);
        assertThat(model.received).as("the chat call was never made").hasSize(5);
    }

    @Test
    void whenTheChatCallFailsAfterTheSummaryWasWrittenTheSummaryIsKeptAndNotPaidForAgain() {
        turns(1, 5, "window");
        model.failure = new IllegalStateException("provider is down");
        assertThatThrownBy(() -> chat.send("asha", "c1", "q6", true, "summary", null, null)).hasMessage("provider is down");
        assertThat(store.history(KEY)).as("the turn was not saved").hasSize(10);
        assertThat(summaries.find(KEY)).as("the summary describes stored turns, so it is still true").isEqualTo(new Summary("summary 1", 6));

        model.failure = null;
        var r = chat.send("asha", "c1", "q6", true, "summary", null, null);
        assertThat(model.summaryRequests).hasSize(1);
        assertThat(r.summaryUsage()).isEqualTo(Usage.NONE);
    }

    @Test
    void deletingAConversationDeletesItsSummaryToo() {
        turns(1, 6, "summary");
        chat.delete("asha", "c1");
        assertThat(summaries.find(KEY)).isEqualTo(Summary.NONE);
        chat.send("asha", "c1", "hello again", true, "summary", null, null);
        assertThat(model.lastSystem()).isEqualTo(Wiring.SYSTEM);
    }

    @Test
    void otherStrategiesIgnoreAStoredSummary() {
        turns(1, 6, "summary");
        var r = chat.send("asha", "c1", "q7", true, "window", null, null);
        assertThat(model.lastSystem()).isEqualTo(Wiring.SYSTEM);
        assertThat(r.summary()).isNull();
        assertThat(r.historySent()).isEqualTo(4);
    }

    // ------------------------------------------------------------------ Spring AI's memory

    @Test
    void springAiMemoryEvictsFromTheStoreWhatFallsOutOfItsWindow() {
        turns(1, 2, "springai");
        assertThat(store.history(KEY)).hasSize(4);
        var r = chat.send("asha", "c1", "q3", true, "springai", null, null);
        assertThat(model.lastTexts()).containsExactly("q1", "answer 1", "q2", "answer 2", "q3");
        assertThat(r.strategy()).isEqualTo("springai");
        assertThat(r.storedMessages()).as("six messages existed for a moment; Spring AI saved only the newest four").isEqualTo(4);
        assertThat(store.history(KEY)).extracting(Turn::text).containsExactly("q2", "answer 2", "q3", "answer 3");
    }

    @Test
    void theOtherStrategiesKeepWhatSpringAiWouldHaveDeleted() {
        turns(1, 3, "window");
        assertThat(store.history(KEY)).as("same window of 4, but nothing is deleted").hasSize(6);
    }

    @Test
    void anOddSpringAiWindowNeverSendsOrStoresAnAnswerWithoutItsQuestion() {
        chat.send("asha", "c1", "q1", true, "springai", 3, null);
        chat.send("asha", "c1", "q2", true, "springai", 3, null);
        assertThat(store.history(KEY)).extracting(Turn::text).as("the newest 3 of 4 would open with an answer, so Spring AI keeps 2").containsExactly("q2", "answer 2");
        chat.send("asha", "c1", "q3", true, "springai", 3, null);
        assertThat(model.received.get(2).get(0).role()).as("a request must open with a user message").isEqualTo(Role.USER);
        assertThat(model.lastTexts()).containsExactly("q2", "answer 2", "q3");
    }

    @Test
    void switchingALongConversationToSpringAiCutsItDownAndDropsItsSummary() {
        turns(1, 6, "summary");
        assertThat(summaries.find(KEY).present()).isTrue();
        var r = chat.send("asha", "c1", "q7", true, "springai", null, null);
        assertThat(model.lastTexts()).containsExactly("q5", "answer 5", "q6", "answer 6", "q7");
        assertThat(r.storedMessages()).isEqualTo(4);
        assertThat(store.history(KEY)).hasSize(4);
        assertThat(summaries.find(KEY)).as("it described messages that no longer exist").isEqualTo(Summary.NONE);
    }

    @Test
    void springAiNeedsAWindowOfAtLeastTwoBecauseOneWouldEraseTheConversation() {
        turns(1, 3, "window");
        for (int tooSmall : new int[] {0, 1}) {
            assertThatThrownBy(() -> chat.send("asha", "c1", "q", true, "springai", tooSmall, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at least 2");
            assertThatThrownBy(() -> chat.preview("asha", "c1", "q", true, "springai", tooSmall, null)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(store.history(KEY)).as("refused before anything was sent or deleted").hasSize(6);
        assertThat(model.received).hasSize(3);
    }

    @Test
    void aSpringAiPreviewReportsTheTrueStoredAndDroppedCountsAndDoesNotEvict() {
        turns(1, 5, "window");
        var p = chat.preview("asha", "c1", "q6", true, "springai", 2, null);
        assertThat(p.messages()).extracting(Turn::text).containsExactly("q5", "answer 5", "q6");
        assertThat(p.storedMessages()).as("what the store holds, not what is sent").isEqualTo(10);
        assertThat(p.historySent()).isEqualTo(2);
        assertThat(p.historyDropped()).isEqualTo(8);
        assertThat(store.history(KEY)).as("a preview changes nothing").hasSize(10);

        var r = chat.send("asha", "c1", "q6", true, "springai", 2, null);
        assertThat(r.historyDropped()).as("the turn says what it left out, before evicting it").isEqualTo(8);
        assertThat(r.storedMessages()).as("after the save only the window is left").isEqualTo(2);
    }

    @Test
    void whenSpringAiCannotSaveTheSummaryIsAlreadyGoneSoNoSummaryOfDeletedMessagesStaysBehind() {
        turns(1, 6, "summary");
        assertThat(summaries.find(KEY).present()).isTrue();
        store.failWrites = new IllegalStateException("ERROR: relation \"chat_memory_turn\" does not exist");
        assertThatThrownBy(() -> chat.send("asha", "c1", "q7", true, "springai", 4, null))
                .isInstanceOf(TurnNotSavedException.class).hasMessage(TurnNotSavedException.MESSAGE);
        assertThat(summaries.find(KEY)).isEqualTo(Summary.NONE);
        assertThat(store.history(KEY)).as("the history itself is untouched").hasSize(12);
    }

    @Test
    void aSaveThatFailsAfterTheModelAnsweredIsReportedAsThatAndHidesTheDatabaseError() {
        store.failWrites = new IllegalStateException("ERROR: relation \"chat_memory_turn\" does not exist");
        assertThatThrownBy(() -> chat.send("asha", "c1", "q1", true, "window", null, null))
                .isInstanceOf(TurnNotSavedException.class).hasMessage(TurnNotSavedException.MESSAGE)
                .hasMessageNotContaining("chat_memory_turn");
        assertThat(model.received).as("the model was called and paid for").hasSize(1);
    }

    @Test
    void anUnknownStrategyIsRejectedBeforeAnythingHappens() {
        assertThatThrownBy(() -> chat.send("asha", "c1", "q", true, "magic", null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(model.received).isEmpty();
    }

    // ------------------------------------------------------------------ compare

    @Test
    void compareShowsEveryStrategyForTheSameMessageWithoutCallingTheModel() {
        turns(1, 5, "window");
        int callsBefore = model.received.size();
        var c = chat.compare("asha", "c1", "q6", 4, 22);
        assertThat(model.received).hasSize(callsBefore);
        assertThat(model.summaryRequests).isEmpty();
        assertThat(c.storedMessages()).isEqualTo(10);
        assertThat(c.window()).isEqualTo(4);
        assertThat(c.budget()).isEqualTo(22);
        assertThat(c.strategies()).extracting(StrategyView::strategy).containsExactly("all", "window", "tokens", "summary");

        StrategyView all = c.strategies().get(0), window = c.strategies().get(1), tokens = c.strategies().get(2), summary = c.strategies().get(3);
        assertThat(all.historySent()).isEqualTo(10);
        assertThat(window.historySent()).isEqualTo(4);
        assertThat(window.historyDropped()).isEqualTo(6);
        assertThat(tokens.historySent()).isEqualTo(4);
        assertThat(window.estimatedTokens()).as("trimming is cheaper than sending everything").isLessThan(all.estimatedTokens());
        assertThat(summary.summaryDue()).isTrue();
        assertThat(summary.usesSummary()).isFalse();
        assertThat(store.history(KEY)).as("comparing changes nothing").hasSize(10);
    }

    @Test
    void compareReportsAnExistingSummaryAndItsLowerCost() {
        turns(1, 6, "summary");
        var c = chat.compare("asha", "c1", "q7", null, null);
        StrategyView all = c.strategies().get(0), summary = c.strategies().get(3);
        assertThat(summary.usesSummary()).isTrue();
        assertThat(summary.summaryDue()).isFalse();
        assertThat(summary.historySent()).isEqualTo(6);
        assertThat(summary.note()).contains("6 old messages");
        assertThat(summary.estimatedTokens()).isLessThan(all.estimatedTokens());
        assertThatThrownBy(() -> chat.compare("asha", "c1", " ", null, null)).isInstanceOf(IllegalArgumentException.class);
    }

    /** The in-memory store, with a switch that makes every write fail the way a database would. */
    static class FailingStore extends InMemoryConversationStore {
        RuntimeException failWrites;

        @Override public void append(ConversationKey key, java.util.List<Turn> turns) {
            if (failWrites != null) throw failWrites;
            super.append(key, turns);
        }

        @Override public void replace(ConversationKey key, java.util.List<Turn> turns) {
            if (failWrites != null) throw failWrites;
            super.replace(key, turns);
        }
    }
}
