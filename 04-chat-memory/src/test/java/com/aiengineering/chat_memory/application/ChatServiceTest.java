package com.aiengineering.chat_memory.application;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Reply;
import com.aiengineering.chat_memory.domain.model.Role;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.model.Usage;
import com.aiengineering.chat_memory.domain.port.Assistant;
import com.aiengineering.chat_memory.infrastructure.memory.InMemoryConversationStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The chat turn (load, trim, call, save) with a scripted model and the in-memory store: no Spring, no key, no network, no database. */
class ChatServiceTest {
    static final String SYSTEM = "Be brief.";

    /** Records every request it receives; answers "answer N", or what the test scripted. */
    static class ScriptedAssistant implements Assistant {
        final List<List<Turn>> received = new ArrayList<>();
        final List<String> systems = new ArrayList<>();
        RuntimeException failure;
        String fixedAnswer;

        @Override
        public Reply reply(String system, List<Turn> messages) {
            if (failure != null) throw failure;
            systems.add(system);
            received.add(List.copyOf(messages));
            String text = fixedAnswer != null ? fixedAnswer : "answer " + received.size();
            return new Reply(text, new Usage(10L * messages.size(), 5), "end_turn");
        }

        List<String> lastTexts() { return received.get(received.size() - 1).stream().map(Turn::text).toList(); }
    }

    InMemoryConversationStore store;
    ScriptedAssistant model;
    ChatService chat;

    @BeforeEach
    void setUp() {
        store = new InMemoryConversationStore();
        model = new ScriptedAssistant();
        chat = new ChatService(store, new SlidingWindowTrimmer(), model, 20, SYSTEM);
    }

    // ------------------------------------------------------------------ the turn

    @Test
    void theFirstMessageSendsOnlyItselfAndStoresTheQuestionAndTheAnswer() {
        var r = chat.send("asha", "c1", "My name is Asha.", true, null);
        assertThat(model.lastTexts()).containsExactly("My name is Asha.");
        assertThat(model.systems).containsExactly(SYSTEM);
        assertThat(r.answer()).isEqualTo("answer 1");
        assertThat(r.historySent()).isZero();
        assertThat(r.storedMessages()).isEqualTo(2);
        assertThat(r.memory()).isTrue();
        assertThat(r.store()).isEqualTo("memory");
        assertThat(r.usage()).isEqualTo(new Usage(10, 5));
        assertThat(r.finishReason()).isEqualTo("end_turn");
        assertThat(store.history(new ConversationKey("asha", "c1"))).containsExactly(Turn.user("My name is Asha."), Turn.assistant("answer 1"));
    }

    @Test
    void theSecondMessageResendsTheFirstTurnSoTheModelCanRememberIt() {
        chat.send("asha", "c1", "My name is Asha.", true, null);
        var r = chat.send("asha", "c1", "What is my name?", true, null);
        assertThat(model.lastTexts()).containsExactly("My name is Asha.", "answer 1", "What is my name?");
        assertThat(model.received.get(1).stream().map(Turn::role)).containsExactly(Role.USER, Role.ASSISTANT, Role.USER);
        assertThat(r.historySent()).isEqualTo(2);
        assertThat(r.storedMessages()).isEqualTo(4);
        assertThat(r.usage().inputTokens()).as("input tokens grow because history is sent again").isEqualTo(30);
    }

    @Test
    void withMemoryOffNothingIsLoadedAndNothingIsSaved() {
        chat.send("asha", "c1", "My name is Asha.", true, null);
        var r = chat.send("asha", "c1", "What is my name?", false, null);
        assertThat(model.lastTexts()).containsExactly("What is my name?");
        assertThat(r.memory()).isFalse();
        assertThat(r.historySent()).isZero();
        assertThat(r.storedMessages()).as("the stateless call reads no history, so it reports none").isZero();
        assertThat(chat.history("asha", "c1").count()).as("and it stored nothing").isEqualTo(2);
    }

    // ------------------------------------------------------------------ isolation

    @Test
    void twoConversationIdsDoNotSeeEachOther() {
        chat.send("asha", "c1", "My name is Asha.", true, null);
        chat.send("asha", "c2", "What is my name?", true, null);
        assertThat(model.lastTexts()).containsExactly("What is my name?");
    }

    @Test
    void anotherUserWithTheSameConversationIdGetsTheirOwnEmptyConversation() {
        chat.send("asha", "c1", "My salary is 90000.", true, null);
        chat.send("ravi", "c1", "What is the salary?", true, null);
        assertThat(model.lastTexts()).containsExactly("What is the salary?");
        assertThat(chat.history("ravi", "c1").messages()).extracting(Turn::text).doesNotContain("My salary is 90000.");
        assertThat(chat.conversations("ravi")).extracting("conversationId").containsExactly("c1");
        assertThat(chat.delete("ravi", "c1").deletedMessages()).isEqualTo(2);
        assertThat(chat.history("asha", "c1").count()).as("ravi's delete did not touch asha's conversation").isEqualTo(2);
    }

    @Test
    void aMissingUserIsTheSharedAnonymousUser() {
        var r = chat.send(null, "c1", "hello", true, null);
        assertThat(r.user()).isEqualTo("anonymous");
        assertThat(chat.history(" ", "c1").count()).isEqualTo(2);
    }

    // ------------------------------------------------------------------ trimming

    @Test
    void theWindowLimitsWhatIsSentButTheStoreKeepsEverything() {
        for (int i = 1; i <= 5; i++) chat.send("asha", "c1", "q" + i, true, null);
        var r = chat.send("asha", "c1", "q6", true, 4);
        assertThat(model.lastTexts()).containsExactly("q4", "answer 4", "q5", "answer 5", "q6");
        assertThat(r.historySent()).isEqualTo(4);
        assertThat(r.historyDropped()).isEqualTo(6);
        assertThat(r.window()).isEqualTo(4);
        assertThat(r.storedMessages()).isEqualTo(12);
        assertThat(chat.history("asha", "c1").messages().get(0)).isEqualTo(Turn.user("q1"));
    }

    @Test
    void aWindowOfZeroSendsNoHistoryButStillSavesTheTurn() {
        chat.send("asha", "c1", "q1", true, null);
        var r = chat.send("asha", "c1", "q2", true, 0);
        assertThat(model.lastTexts()).containsExactly("q2");
        assertThat(r.historyDropped()).isEqualTo(2);
        assertThat(r.storedMessages()).isEqualTo(4);
    }

    @Test
    void theConfiguredDefaultWindowAppliesWhenTheRequestGivesNone() {
        chat = new ChatService(store, new SlidingWindowTrimmer(), model, 2, SYSTEM);
        for (int i = 1; i <= 3; i++) chat.send("asha", "c1", "q" + i, true, null);
        assertThat(model.lastTexts()).containsExactly("q2", "answer 2", "q3");
        assertThat(chat.settings().defaultWindow()).isEqualTo(2);
    }

    // ------------------------------------------------------------------ preview

    @Test
    void previewShowsExactlyWhatSendWouldSendAndCallsNoModel() {
        chat.send("asha", "c1", "My name is Asha.", true, null);
        var p = chat.preview("asha", "c1", "What is my name?", true, null);
        assertThat(model.received).as("only the one send called the model").hasSize(1);
        assertThat(p.messages()).extracting(Turn::text).containsExactly("My name is Asha.", "answer 1", "What is my name?");
        assertThat(p.system()).isEqualTo(SYSTEM);
        assertThat(p.storedMessages()).isEqualTo(2);
        assertThat(p.historySent()).isEqualTo(2);
        assertThat(p.estimatedTokens()).isGreaterThan(0);
        assertThat(chat.history("asha", "c1").count()).as("a preview stores nothing").isEqualTo(2);

        chat.send("asha", "c1", "What is my name?", true, null);
        assertThat(model.received.get(1)).as("send sent what the preview showed").isEqualTo(p.messages());
    }

    @Test
    void previewWithMemoryOffShowsTheStatelessRequest() {
        chat.send("asha", "c1", "My name is Asha.", true, null);
        var p = chat.preview("asha", "c1", "What is my name?", false, null);
        assertThat(p.messages()).containsExactly(Turn.user("What is my name?"));
        assertThat(p.memory()).isFalse();
    }

    // ------------------------------------------------------------------ failures

    @Test
    void aFailedModelCallLeavesTheHistoryUntouched() {
        chat.send("asha", "c1", "q1", true, null);
        model.failure = new IllegalStateException("provider is down");
        assertThatThrownBy(() -> chat.send("asha", "c1", "q2", true, null)).hasMessage("provider is down");
        assertThat(chat.history("asha", "c1").messages()).as("no question without its answer").containsExactly(Turn.user("q1"), Turn.assistant("answer 1"));
    }

    @Test
    void anEmptyAnswerIsNotSavedBecauseItWouldBreakEveryLaterCall() {
        model.fixedAnswer = "  ";
        assertThatThrownBy(() -> chat.send("asha", "c1", "q1", true, null)).isInstanceOf(IllegalStateException.class).hasMessageContaining("Nothing was saved");
        assertThat(chat.history("asha", "c1").count()).isZero();
    }

    @Test
    void badInputIsRejectedBeforeTheStoreOrTheModelIsTouched() {
        assertThatThrownBy(() -> chat.send("asha", "c1", " ", true, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> chat.send("asha", "bad id", "hi", true, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> chat.send("asha", "c1", "hi", true, 101)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> chat.preview("asha", "c1", "", true, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(model.received).isEmpty();
        assertThat(chat.conversations("asha")).isEmpty();
    }

    @Test
    void aDefaultWindowOutsideTheLimitsStopsTheApplicationAtStartUp() {
        assertThatThrownBy(() -> new ChatService(store, new SlidingWindowTrimmer(), model, 500, SYSTEM)).isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ lifecycle

    @Test
    void historyOfAnUnknownConversationIsEmptyAndDeletingTwiceIsNotAnError() {
        assertThat(chat.history("asha", "nope").messages()).isEmpty();
        chat.send("asha", "c1", "q1", true, null);
        assertThat(chat.history("asha", "c1").estimatedTokens()).isGreaterThan(0);
        assertThat(chat.delete("asha", "c1").deletedMessages()).isEqualTo(2);
        assertThat(chat.delete("asha", "c1").deletedMessages()).isZero();
        chat.send("asha", "c1", "What did I say before?", true, null);
        assertThat(model.lastTexts()).as("after a delete the model starts from nothing").containsExactly("What did I say before?");
    }

    @Test
    void theConversationListHoldsOnlyTheCallersConversationsWithTheirSizes() {
        chat.send("asha", "b", "q", true, null);
        chat.send("asha", "a", "q", true, null);
        chat.send("asha", "a", "q", true, null);
        chat.send("ravi", "z", "q", true, null);
        assertThat(chat.conversations("asha")).extracting("conversationId", "messages")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("a", 4), org.assertj.core.groups.Tuple.tuple("b", 2));
    }
}
