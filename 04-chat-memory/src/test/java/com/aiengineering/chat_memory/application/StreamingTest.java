package com.aiengineering.chat_memory.application;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.model.TurnEvent;
import com.aiengineering.chat_memory.infrastructure.memory.InMemoryConversationStore;
import com.aiengineering.chat_memory.infrastructure.memory.InMemorySummaryStore;
import com.aiengineering.chat_memory.support.ScriptedAssistant;
import com.aiengineering.chat_memory.support.Wiring;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A streamed turn: the same four steps, with the save happening only when the stream has ended with a complete answer. */
class StreamingTest {
    static final ConversationKey KEY = new ConversationKey("asha", "c1");

    InMemoryConversationStore store;
    ScriptedAssistant model;
    ChatService chat;

    @BeforeEach
    void setUp() {
        store = new InMemoryConversationStore();
        model = new ScriptedAssistant();
        chat = Wiring.chat(store, new InMemorySummaryStore(), model, 20);
    }

    private List<TurnEvent> stream(String message) {
        return chat.stream("asha", "c1", message, true, null, null, null).collectList().block();
    }

    @Test
    void piecesArriveFirstThenOneResultAndOnlyThenIsTheTurnStored() {
        var events = stream("My name is Asha.");
        assertThat(events).hasSize(3);
        assertThat(events.get(0)).isEqualTo(new TurnEvent.Delta("answ"));
        assertThat(events.get(1)).isEqualTo(new TurnEvent.Delta("er 1"));
        var result = ((TurnEvent.Result) events.get(2)).result();
        assertThat(result.answer()).as("the saved answer is the pieces put together").isEqualTo("answer 1");
        assertThat(result.storedMessages()).isEqualTo(2);
        assertThat(result.usage().inputTokens()).isEqualTo(10);
        assertThat(store.history(KEY)).containsExactly(Turn.user("My name is Asha."), Turn.assistant("answer 1"));
    }

    @Test
    void aStreamedTurnRemembersEarlierTurnsLikeABlockingOne() {
        chat.send("asha", "c1", "My name is Asha.", true, null, null, null);
        stream("What is my name?");
        assertThat(model.lastTexts()).containsExactly("My name is Asha.", "answer 1", "What is my name?");
        assertThat(store.history(KEY)).hasSize(4);
    }

    @Test
    void aStreamThatBreaksHalfwayEndsWithAProblemAndSavesNothing() {
        model.streamFailureAfterPieces = new IllegalStateException("upstream said: key sk-abcdef123456 is invalid");
        var events = stream("hello");
        assertThat(events).hasSize(2);
        assertThat(events.get(0)).isInstanceOf(TurnEvent.Delta.class);
        var problem = (TurnEvent.Problem) events.get(1);
        assertThat(problem.message()).contains("The model call failed").contains("not saved").doesNotContain("sk-abcdef123456");
        assertThat(store.history(KEY)).as("half an answer is not an answer").isEmpty();
    }

    @Test
    void aSaveThatFailsAfterACompleteStreamIsNotBlamedOnTheModel() {
        var failing = new InMemoryConversationStore() {
            @Override public void append(ConversationKey key, java.util.List<Turn> turns) { throw new IllegalStateException("ERROR: relation \"chat_memory_turn\" does not exist"); }
        };
        var events = Wiring.chat(failing, new InMemorySummaryStore(), model, 20).stream("asha", "c1", "hello", true, null, null, null).collectList().block();
        assertThat(events).as("the whole answer arrived first").hasSize(3);
        var problem = (TurnEvent.Problem) events.get(2);
        assertThat(problem.message()).isEqualTo(TurnNotSavedException.MESSAGE).doesNotContain("chat_memory_turn").doesNotContain("model call failed");
    }

    @Test
    void aCallerWhoStopsListeningLeavesNothingSaved() {
        var firstPieceOnly = chat.stream("asha", "c1", "hello", true, null, null, null).take(1).collectList().block();
        assertThat(firstPieceOnly).hasSize(1);
        assertThat(store.history(KEY)).isEmpty();
    }

    @Test
    void anEmptyStreamedAnswerIsAProblemNotASavedTurn() {
        model.fixedAnswer = " ";
        var events = stream("hello");
        assertThat(events.get(events.size() - 1)).isInstanceOf(TurnEvent.Problem.class);
        assertThat(((TurnEvent.Problem) events.get(events.size() - 1)).message()).contains("returned no text");
        assertThat(store.history(KEY)).isEmpty();
    }

    @Test
    void badInputFailsBeforeAnyStreamExists() {
        assertThatThrownBy(() -> chat.stream("asha", "c1", " ", true, null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> chat.stream("asha", "c1", "hi", true, "magic", null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(model.received).isEmpty();
    }

    @Test
    void memoryOffStreamsAStatelessAnswerAndStoresNothing() {
        chat.send("asha", "c1", "My name is Asha.", true, null, null, null);
        var events = chat.stream("asha", "c1", "What is my name?", false, null, null, null).collectList().block();
        assertThat(model.lastTexts()).containsExactly("What is my name?");
        assertThat(((TurnEvent.Result) events.get(events.size() - 1)).result().memory()).isFalse();
        assertThat(store.history(KEY)).hasSize(2);
    }
}
