package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.Answer;
import com.aiengineering.rag_advanced.domain.model.Augmented;
import com.aiengineering.rag_advanced.domain.model.Citation;
import com.aiengineering.rag_advanced.domain.model.Comparison;
import com.aiengineering.rag_advanced.domain.model.Expanded;
import com.aiengineering.rag_advanced.domain.model.FrameworkAnswer;
import com.aiengineering.rag_advanced.domain.model.Rewritten;
import com.aiengineering.rag_advanced.domain.model.Scored;
import com.aiengineering.rag_advanced.domain.model.SearchMode;
import com.aiengineering.rag_advanced.domain.model.SearchOptions;
import com.aiengineering.rag_advanced.domain.model.Settings;
import com.aiengineering.rag_advanced.domain.model.StoredChunk;
import com.aiengineering.rag_advanced.domain.rule.PromptBuilder;
import com.aiengineering.rag_advanced.support.ScriptedAssistant.Kind;
import com.aiengineering.rag_advanced.support.Wiring;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RagServiceTest {
    private final Wiring w = new Wiring().withSample();

    @Test
    void optionsAreCheckedAndFilledWithTheDefaults() {
        SearchOptions o = w.rag.options("northwind", " ", "  Is delivery free? ", null, null, null, null, null, null, null);
        assertThat(o).isEqualTo(new SearchOptions("northwind", null, "Is delivery free?", List.of(), SearchMode.VECTOR, false, 0, false, 3, Wiring.THRESHOLD));
        SearchOptions all = w.rag.options("northwind", "spare-parts", "q", List.of("a"), "hybrid", true, 2, true, 5, 0.4);
        assertThat(all).isEqualTo(new SearchOptions("northwind", "spare-parts", "q", List.of("a"), SearchMode.HYBRID, true, 2, true, 5, 0.4));
        assertThatThrownBy(() -> w.rag.options(" northwind ", null, "q", null, null, null, null, null, null, null)).as("a tenant is an exact name: it is not tidied up")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.rag.options(null, null, "q", null, null, null, null, null, null, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("tenant");
        assertThatThrownBy(() -> w.rag.options("northwind", null, " ", null, null, null, null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.rag.options("northwind", null, "q", null, "bm25", null, null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.rag.options("northwind", null, "q", null, null, null, 4, null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.rag.options("northwind", null, "q", null, null, null, null, null, 9, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(w.assistant.prompts).isEmpty();
    }

    @Test
    void anAnswerIsBuiltFromThePassagesAndItsCitationsAreChecked() {
        w.assistant.willSay("Wash it at 30 degrees [1]. Never use softener [1], see also [9].");
        Answer a = w.rag.ask(Wiring.northwind("How do I wash my jacket?"));
        assertThat(a.modelCalled()).isTrue();
        assertThat(a.answer()).startsWith("Wash it at 30 degrees [1].");
        assertThat(a.saidUnknown()).isFalse();
        assertThat(a.citations()).containsExactly(new Citation(1, "care-guide", 1));
        assertThat(a.unknownCitations()).containsExactly(9);
        assertThat(a.prompt().user()).startsWith("<context>\n[1] (source: care-guide)\nWashing waterproof jackets\nWash waterproof jackets at 30 degrees")
                .endsWith("Question: How do I wash my jacket?");
        assertThat(a.prompt().user().split("\\(source: ", -1)).as("one block per passage").hasSize(a.retrieval().used() + 1);
        assertThat(w.assistant.kinds).containsExactly(Kind.ANSWER);
        assertThat(a.inputTokens()).isEqualTo(101);
        assertThat(a.outputTokens()).isEqualTo(10);
        assertThat(a.retrieval().helperCalls()).isZero();
    }

    @Test
    void whenNothingIsFoundTheModelIsNotAsked() {
        Answer a = w.rag.ask(Wiring.northwind("What is the capital of France?"));
        assertThat(a.answer()).isEqualTo(PromptBuilder.UNKNOWN);
        assertThat(a.modelCalled()).isFalse();
        assertThat(a.saidUnknown()).isTrue();
        assertThat(a.prompt()).isNull();
        assertThat(a.citations()).isEmpty();
        assertThat(a.inputTokens()).isZero();
        assertThat(w.assistant.prompts).isEmpty();
    }

    @Test
    void theModelsOwnIDoNotKnowIsRecognised() {
        w.assistant.willSay(PromptBuilder.UNKNOWN);
        Answer a = w.rag.ask(Wiring.northwind("How do I wash my jacket?"));
        assertThat(a.modelCalled()).isTrue();
        assertThat(a.saidUnknown()).isTrue();
        assertThat(a.citations()).isEmpty();
    }

    @Test
    void theRewrittenQuestionIsTheOneAnsweredBecauseTheAnswerCallDoesNotSeeTheConversation() {
        w.assistant.rewritesTo("How long is the warranty of the Trailhead 2 tent?").willSay("5 years [1].");
        Answer a = w.rag.ask(Wiring.with(Wiring.history(Wiring.northwind("How long is its warranty?"), "Tell me about the Trailhead 2 tent."), SearchMode.HYBRID, true, 0, false));
        assertThat(a.question()).as("what the person typed").isEqualTo("How long is its warranty?");
        assertThat(a.prompt().user()).endsWith("Question: How long is the warranty of the Trailhead 2 tent?").doesNotContain("Tell me about");
        assertThat(a.citations()).containsExactly(new Citation(1, "products", 1));
        assertThat(w.assistant.kinds).containsExactly(Kind.REWRITE, Kind.ANSWER);
        assertThat(a.retrieval().helperCalls()).isEqualTo(1);
        assertThat(a.inputTokens()).as("the answer call's own tokens; the helper's are in the retrieval").isEqualTo(102);
    }

    @Test
    void compareAnswersOnceThePlainWayAndOnceWithTheSwitches() {
        w.assistant.rewritesTo("How long is the warranty of the Trailhead 2 tent?").willSay("Plain answer [1].", "Advanced answer [1].");
        Comparison c = w.rag.compare(Wiring.with(Wiring.history(Wiring.northwind("How long is its warranty?"), "Tell me about the Trailhead 2 tent."), SearchMode.HYBRID, true, 0, false));
        assertThat(c.question()).isEqualTo("How long is its warranty?");
        assertThat(c.basic().retrieval().mode()).isEqualTo("vector");
        assertThat(c.basic().retrieval().helperCalls()).isZero();
        assertThat(c.basic().retrieval().searched()).isEqualTo("How long is its warranty?");
        assertThat(c.basic().answer()).isEqualTo("Plain answer [1].");
        assertThat(c.advanced().retrieval().mode()).isEqualTo("hybrid");
        assertThat(c.advanced().retrieval().helperCalls()).isEqualTo(1);
        assertThat(c.advanced().answer()).isEqualTo("Advanced answer [1].");
        assertThat(c.advanced().retrieval().candidates().get(0).section()).isEqualTo("Trailhead 2 tent");
        assertThat(w.assistant.kinds).containsExactly(Kind.ANSWER, Kind.REWRITE, Kind.ANSWER);
    }

    @Test
    void anEmptyReplyIsAFaultNotAnAnswer() {
        w.assistant.willSay("  ");
        assertThatThrownBy(() -> w.rag.ask(Wiring.northwind("How do I wash my jacket?"))).isInstanceOf(IllegalStateException.class).hasMessage("The model returned no text (stop reason: stop).");
    }

    @Test
    void theRewriteAndExpandStepsCanBeRunOnTheirOwn() {
        Rewritten none = w.rag.rewrite(" How long is its warranty? ", null);
        assertThat(none).isEqualTo(new Rewritten("How long is its warranty?", "How long is its warranty?", false, false, 0, 0));
        w.assistant.rewritesTo("\"How long is the tent's warranty?\"");
        Rewritten r = w.rag.rewrite("How long is its warranty?", List.of("Tell me about the tent."));
        assertThat(r.standalone()).isEqualTo("How long is the tent's warranty?");
        assertThat(r.changed()).isTrue();
        assertThat(r.modelCalled()).isTrue();
        assertThat(r.inputTokens()).isEqualTo(101);

        w.assistant.expandsTo("1. Is shipping free?\n2. Do I pay for delivery?\n3. One too many?");
        Expanded e = w.rag.expand("Is delivery free?", null);
        assertThat(w.assistant.last(Kind.EXPAND).system()).as("the configured number when none is given").contains("2 other wordings");
        assertThat(e.queries()).containsExactly("Is delivery free?", "Is shipping free?", "Do I pay for delivery?");
        w.rag.expand("Is delivery free?", 3);
        assertThat(w.assistant.last(Kind.EXPAND).system()).contains("3 other wordings");
        assertThatThrownBy(() -> w.rag.expand("q", 4)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.rag.rewrite(" ", null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(w.embeddings.calls).as("neither step searches: only the sample ingest embedded").hasSize(7);
    }

    @Test
    void theFrameworkPathHandsOverCheckedValuesAndAnswersFromThePromptItGetsBack() {
        StoredChunk chunk = new StoredChunk("id", "globex", "returns-and-shipping", 2, "Shipping", "Standard delivery takes 7 to 10 business days.", "Standard delivery takes 7 to 10 business days.");
        w.frameworkResult = new Augmented("Context information is below.\n---\nStandard delivery takes 7 to 10 business days.\n---\nQuery: How long?", List.of(new Scored(chunk, 0.45)));
        w.assistant.willSay("7 to 10 business days.");
        FrameworkAnswer a = w.rag.askWithFramework("globex", " How long? ", List.of("Do you ship?"), true, 2, null, null);
        assertThat(w.frameworkCalls).containsExactly("globex|How long?|1|true|2|3|" + Wiring.THRESHOLD);
        assertThat(a.tenant()).isEqualTo("globex");
        assertThat(a.answer()).isEqualTo("7 to 10 business days.");
        assertThat(a.modelCalled()).isTrue();
        assertThat(a.retrieved()).hasSize(1);
        assertThat(a.prompt().system()).as("the framework puts everything into one user message").isNull();
        assertThat(a.prompt().user()).startsWith("Context information is below.");
        assertThat(w.assistant.last(Kind.ANSWER).user()).isEqualTo(a.prompt().user());
        assertThat(a.inputTokens()).isEqualTo(101);
    }

    @Test
    void theFrameworkPathDoesNotAskTheModelWhenNothingWasRetrieved() {
        FrameworkAnswer a = w.rag.askWithFramework("globex", "What is the capital of France?", null, null, null, null, null);
        assertThat(w.frameworkCalls).containsExactly("globex|What is the capital of France?|0|false|0|3|" + Wiring.THRESHOLD);
        assertThat(a.answer()).isEqualTo(PromptBuilder.UNKNOWN);
        assertThat(a.modelCalled()).isFalse();
        assertThat(a.prompt()).isNull();
        assertThat(w.assistant.prompts).isEmpty();
        assertThatThrownBy(() -> w.rag.askWithFramework("", "q", null, null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.rag.askWithFramework("globex", "q", null, null, 7, null, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theSettingsSayWhatThePageNeedsBeforeItsFirstCall() {
        Settings s = w.rag.settings();
        assertThat(s.store()).isEqualTo("fake");
        assertThat(s.strategies()).containsExactly("fixed", "headings", "parent-child");
        assertThat(s.modes()).containsExactly("vector", "keyword", "hybrid");
        assertThat(s.topK()).isEqualTo(3);
        assertThat(s.candidates()).isEqualTo(8);
        assertThat(s.rerankMin()).isEqualTo(3);
        assertThat(s.textMax()).isEqualTo(50_000);
        assertThat(s.tenants()).containsExactly("northwind", "globex");
        assertThat(s.sampleSources()).hasSize(6).contains("spare-parts");
    }
}
