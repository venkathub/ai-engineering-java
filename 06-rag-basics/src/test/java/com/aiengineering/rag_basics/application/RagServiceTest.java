package com.aiengineering.rag_basics.application;

import com.aiengineering.rag_basics.domain.model.Answer;
import com.aiengineering.rag_basics.domain.model.Citation;
import com.aiengineering.rag_basics.domain.model.Comparison;
import com.aiengineering.rag_basics.domain.model.FrameworkAnswer;
import com.aiengineering.rag_basics.domain.model.Hit;
import com.aiengineering.rag_basics.domain.model.Retrieval;
import com.aiengineering.rag_basics.domain.model.Settings;
import com.aiengineering.rag_basics.domain.rule.PromptBuilder;
import com.aiengineering.rag_basics.support.Wiring;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RagServiceTest {
    private static final String RETURN_QUESTION = "How do I return an item for a refund?";
    private static final String OFF_TOPIC = "Which planet is largest?";

    private Wiring w;
    private RagService rag;

    @BeforeEach
    void wire() {
        w = new Wiring().withShop();
        rag = w.rag;
    }

    // ------------------------------------------------------------------ search

    @Test
    void searchReturnsTheClosestChunksBestFirstAndMarksWhichPassTheThreshold() {
        int before = w.embeddings.calls.size();
        Retrieval r = rag.search(RETURN_QUESTION, null, null);
        assertThat(r.topK()).isEqualTo(4);
        assertThat(r.threshold()).isEqualTo(0.25);
        assertThat(r.hits()).as("all three chunks come back: top-k is 4 and there are 3").hasSize(3);
        assertThat(r.hits().get(0).source()).isEqualTo("refunds");
        assertThat(r.hits().get(0).score()).isGreaterThan(0.5);
        assertThat(r.hits()).extracting(Hit::used).containsExactly(true, false, false);
        assertThat(r.used()).isEqualTo(1);
        assertThat(w.embeddings.calls.size() - before).as("one embedding call, for the question").isEqualTo(1);
        assertThat(w.assistant.prompts).as("no chat model").isEmpty();
    }

    @Test
    void topKLimitsHowManyAreFetchedAndTheThresholdHowManyAreUsed() {
        assertThat(rag.search(RETURN_QUESTION, 1, null).hits()).hasSize(1);
        assertThat(rag.search(RETURN_QUESTION, 3, 0.0).used()).as("threshold 0 uses everything").isEqualTo(3);
        assertThat(rag.search(RETURN_QUESTION, 3, 0.99).used()).isZero();
        assertThatThrownBy(() -> rag.search(RETURN_QUESTION, 11, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rag.search(" ", null, null)).isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ ask

    @Test
    void askSendsOnlyTheUsedChunksAndReturnsTheAnswerWithItsSources() {
        w.assistant.willSay("You can return it within 45 days [1].");
        Answer a = rag.ask(RETURN_QUESTION, null, null, null);
        assertThat(a.modelCalled()).isTrue();
        assertThat(a.answer()).isEqualTo("You can return it within 45 days [1].");
        assertThat(a.style()).isEqualTo("guarded");
        assertThat(a.citations()).containsExactly(new Citation(1, "refunds", 1));
        assertThat(a.unknownCitations()).isEmpty();
        assertThat(a.saidUnknown()).isFalse();
        assertThat(a.hits()).as("near misses are still shown").hasSize(3);
        assertThat(a.inputTokens()).isEqualTo(101);
        assertThat(a.outputTokens()).isEqualTo(10);
        assertThat(w.assistant.prompts).hasSize(1);
        assertThat(a.prompt()).as("what is returned is what was sent").isEqualTo(w.assistant.prompts.get(0));
        assertThat(a.prompt().user()).contains("[1] (source: refunds)").contains(Wiring.REFUND).endsWith("Question: " + RETURN_QUESTION)
                .doesNotContain(Wiring.SHIPPING).doesNotContain(Wiring.PASSWORD);
    }

    @Test
    void whenNothingPassesTheThresholdTheModelIsNotCalled() {
        Answer a = rag.ask(OFF_TOPIC, null, null, null);
        assertThat(a.modelCalled()).isFalse();
        assertThat(a.answer()).isEqualTo(PromptBuilder.UNKNOWN);
        assertThat(a.saidUnknown()).isTrue();
        assertThat(a.prompt()).isNull();
        assertThat(a.inputTokens()).isZero();
        assertThat(a.hits()).as("the closest chunks are still shown, as not used").hasSize(3).noneMatch(Hit::used);
        assertThat(w.assistant.prompts).isEmpty();
    }

    @Test
    void aModelThatSaysItDoesNotKnowIsRecognisedAndAMadeUpReferenceIsReported() {
        w.assistant.willSay(PromptBuilder.UNKNOWN, "It says so in [1] and [5].");
        assertThat(rag.ask(RETURN_QUESTION, null, null, null).saidUnknown()).isTrue();
        Answer invented = rag.ask(RETURN_QUESTION, null, null, null);
        assertThat(invented.citations()).extracting(Citation::number).containsExactly(1);
        assertThat(invented.unknownCitations()).containsExactly(5);
    }

    @Test
    void theNaiveStylePutsTheChunksInTheSystemPrompt() {
        Answer a = rag.ask(RETURN_QUESTION, null, null, "naive");
        assertThat(a.style()).isEqualTo("naive");
        assertThat(a.prompt().user()).isEqualTo(RETURN_QUESTION);
        assertThat(a.prompt().system()).contains(Wiring.REFUND).doesNotContain("<context>");
        assertThatThrownBy(() -> rag.ask(RETURN_QUESTION, null, null, "loose")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anEmptyReplyOrAFailingModelIsAFailureNotAnAnswer() {
        w.assistant.willSay("   ");
        assertThatThrownBy(() -> rag.ask(RETURN_QUESTION, null, null, null)).isInstanceOf(IllegalStateException.class).hasMessageContaining("no text").hasMessageContaining("stop");
        w.assistant.failure = new IllegalStateException("provider down");
        assertThatThrownBy(() -> rag.ask(RETURN_QUESTION, null, null, null)).hasMessage("provider down");
    }

    // ------------------------------------------------------------------ compare

    @Test
    void compareAsksTheBareQuestionAndTheGroundedOne() {
        w.assistant.willSay("Usually 30 days.", "Within 45 days [1].");
        Comparison c = rag.compare(RETURN_QUESTION, null, null);
        assertThat(c.withoutRag().answer()).isEqualTo("Usually 30 days.");
        assertThat(c.withoutRag().prompt().user()).isEqualTo(RETURN_QUESTION);
        assertThat(c.withoutRag().prompt().system()).doesNotContain("45 days");
        assertThat(c.withRag().answer()).isEqualTo("Within 45 days [1].");
        assertThat(c.withRag().prompt().user()).contains(Wiring.REFUND);
        assertThat(w.assistant.prompts).hasSize(2);
        assertThat(w.embeddings.calls.size()).as("three ingests and one question: retrieval is done once for both halves").isEqualTo(4);
    }

    @Test
    void compareMakesOnlyTheBareCallWhenNothingRelevantIsFound() {
        Comparison c = rag.compare(OFF_TOPIC, null, null);
        assertThat(c.withRag().modelCalled()).isFalse();
        assertThat(c.withRag().answer()).isEqualTo(PromptBuilder.UNKNOWN);
        assertThat(w.assistant.prompts).hasSize(1);
    }

    // ------------------------------------------------------------------ Spring AI's advisor

    @Test
    void theAdvisorBuildsItsOwnPromptFromTheSameStore() {
        w.assistant.willSay("Within 45 days.");
        FrameworkAnswer a = rag.askWithFramework(RETURN_QUESTION, null, null);
        assertThat(a.modelCalled()).isTrue();
        assertThat(a.answer()).isEqualTo("Within 45 days.");
        assertThat(a.hits()).as("the advisor applies the threshold itself: only what it used comes back").hasSize(1).allMatch(Hit::used);
        assertThat(a.hits().get(0).source()).isEqualTo("refunds");
        assertThat(a.hits().get(0).score()).isGreaterThan(0.5);
        assertThat(a.prompt().system()).as("the advisor puts everything in the user message").isNull();
        assertThat(a.prompt().user()).startsWith(RETURN_QUESTION).contains(Wiring.REFUND).contains("Context information is below").doesNotContain(Wiring.SHIPPING)
                .doesNotContain("[1]");
        assertThat(w.assistant.prompts.get(0)).isEqualTo(a.prompt());
    }

    @Test
    void theAdvisorPathAlsoSkipsTheModelWhenNothingIsRetrieved() {
        FrameworkAnswer a = rag.askWithFramework(OFF_TOPIC, null, null);
        assertThat(a.modelCalled()).isFalse();
        assertThat(a.answer()).isEqualTo(PromptBuilder.UNKNOWN);
        assertThat(a.hits()).isEmpty();
        assertThat(a.prompt()).isNull();
        assertThat(w.assistant.prompts).isEmpty();
        assertThat(rag.askWithFramework(RETURN_QUESTION, 3, 0.0).hits()).as("top-k and threshold reach the advisor").hasSize(3);
    }

    @Test
    void settingsDescribeTheDefaultsAndLimits() {
        Settings s = rag.settings();
        assertThat(s.store()).isEqualTo("memory");
        assertThat(s.chunkSize()).isEqualTo(500);
        assertThat(s.topK()).isEqualTo(4);
        assertThat(s.threshold()).isEqualTo(0.25);
        assertThat(s.styles()).containsExactly("guarded", "naive");
        assertThat(s.fileTypes()).contains("pdf", "txt");
        assertThat(s.sampleSources()).containsExactly("refund-policy", "shipping", "account-help");
    }
}
