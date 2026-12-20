package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.Candidate;
import com.aiengineering.rag_advanced.domain.model.Passage;
import com.aiengineering.rag_advanced.domain.model.Retrieval;
import com.aiengineering.rag_advanced.domain.model.SearchMode;
import com.aiengineering.rag_advanced.domain.model.SearchOptions;
import com.aiengineering.rag_advanced.domain.model.Step;
import com.aiengineering.rag_advanced.support.ScriptedAssistant.Kind;
import com.aiengineering.rag_advanced.support.Wiring;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The pipeline stage by stage, on the sample documents, with fake models: which stage runs, what it costs, what it changes. */
class RetrieverTest {
    private static final String FOLLOW_UP = "How long is its warranty?";
    private final Wiring w = new Wiring().withSample();
    private final int afterIngest = w.embeddings.calls.size();

    private int embeddingCalls() {
        return w.embeddings.calls.size() - afterIngest;
    }

    private static List<String> names(Retrieval r) {
        return r.steps().stream().map(Step::name).toList();
    }

    @Test
    void withEverySwitchOffItIsOneEmbeddingCallAndNoChatCall() {
        Retrieval r = w.retriever.retrieve(Wiring.northwind("How do I wash my jacket?"));
        assertThat(names(r)).containsExactly("search", "select");
        assertThat(r.mode()).isEqualTo("vector");
        assertThat(r.queries()).containsExactly("How do I wash my jacket?");
        assertThat(r.searched()).isEqualTo(r.question());
        assertThat(r.embeddingCalls()).isEqualTo(1);
        assertThat(embeddingCalls()).isEqualTo(1);
        assertThat(r.helperCalls()).isZero();
        assertThat(w.assistant.prompts).isEmpty();
        Candidate first = r.candidates().get(0);
        assertThat(first.source()).isEqualTo("care-guide");
        assertThat(first.number()).isEqualTo(1);
        assertThat(first.vectorRank()).isEqualTo(1);
        assertThat(first.vectorScore()).isGreaterThan(Wiring.THRESHOLD);
        assertThat(first.keywordRank()).isNull();
        assertThat(first.fusedRank()).as("one list needs no merging").isNull();
        assertThat(first.rerankScore()).isNull();
        assertThat(r.used()).isBetween(1, 3);
        assertThat(r.passages()).hasSize(r.used());
        assertThat(r.candidates().stream().filter(Candidate::used).count()).isEqualTo(r.used());
        assertThat(r.candidates().size()).as("never more than the candidate limit").isLessThanOrEqualTo(8);
    }

    @Test
    void topKLimitsThePassagesNotTheCandidates() {
        SearchOptions one = new SearchOptions("northwind", null, "spare part for the tent", List.of(), SearchMode.VECTOR, false, 0, false, 1, Wiring.THRESHOLD);
        Retrieval r = w.retriever.retrieve(one);
        assertThat(r.used()).isEqualTo(1);
        assertThat(r.candidates().size()).isGreaterThan(1);
        assertThat(r.candidates().subList(1, r.candidates().size())).allSatisfy(c -> assertThat(c.used()).isFalse());
    }

    @Test
    void vectorHitsBelowTheThresholdAreDroppedAndThenNothingIsUsed() {
        Retrieval r = w.retriever.retrieve(Wiring.northwind("What is the capital of France?"));
        assertThat(r.candidates()).isEmpty();
        assertThat(r.used()).isZero();
        assertThat(r.steps().get(0).detail()).contains("below the threshold");
        assertThat(r.steps().get(r.steps().size() - 1).detail()).contains("Nothing usable");
        Retrieval hybrid = w.retriever.retrieve(Wiring.with(Wiring.northwind("What is the capital of France?"), SearchMode.HYBRID, false, 0, true));
        assertThat(hybrid.used()).isZero();
        assertThat(names(hybrid)).as("nothing to merge and nothing to rerank").containsExactly("search", "select");
        assertThat(w.assistant.prompts).as("no rerank call for an empty list").isEmpty();
    }

    @Test
    void keywordModeEmbedsNothing() {
        Retrieval r = w.retriever.retrieve(Wiring.with(Wiring.northwind("How much is NW-3717?"), SearchMode.KEYWORD, false, 0, false));
        assertThat(r.embeddingCalls()).isZero();
        assertThat(embeddingCalls()).isZero();
        assertThat(r.candidates().get(0).section()).isEqualTo("Spare part NW-3717");
        assertThat(r.candidates()).allSatisfy(c -> {
            assertThat(c.keywordRank()).isNotNull();
            assertThat(c.vectorRank()).isNull();
        });
        assertThat(names(r)).containsExactly("search", "select");
    }

    @Test
    void hybridRunsBothSearchesAndMergesThemByRank() {
        Retrieval r = w.retriever.retrieve(Wiring.with(Wiring.northwind("How much is NW-3717?"), SearchMode.HYBRID, false, 0, false));
        assertThat(names(r)).containsExactly("search", "fuse", "select");
        assertThat(r.embeddingCalls()).isEqualTo(1);
        assertThat(r.helperCalls()).as("merging is arithmetic").isZero();
        List<Candidate> all = r.candidates();
        for (int i = 0; i < all.size(); i++) assertThat(all.get(i).fusedRank()).isEqualTo(i + 1);
        for (int i = 1; i < all.size(); i++) assertThat(all.get(i).fusedScore()).isLessThanOrEqualTo(all.get(i - 1).fusedScore());
        Candidate first = all.get(0);
        assertThat(first.section()).isEqualTo("Spare part NW-3717");
        assertThat(first.vectorRank()).isNotNull();
        assertThat(first.keywordRank()).isEqualTo(1);
        assertThat(first.fusedScore()).as("found by both: points from both lists").isGreaterThan(1.0 / 61);
    }

    @Test
    void rewriteWithoutHistoryMakesNoCall() {
        Retrieval r = w.retriever.retrieve(Wiring.with(Wiring.northwind(FOLLOW_UP), SearchMode.VECTOR, true, 0, false));
        assertThat(names(r)).containsExactly("rewrite", "search", "select");
        assertThat(r.steps().get(0).detail()).contains("Skipped");
        assertThat(r.helperCalls()).isZero();
        assertThat(w.assistant.prompts).isEmpty();
        assertThat(r.searched()).isEqualTo(FOLLOW_UP);
    }

    @Test
    void rewriteWithHistorySearchesTheStandaloneQuestion() {
        SearchOptions typed = Wiring.history(Wiring.northwind(FOLLOW_UP), "Tell me about the Trailhead 2 tent.", "It is a two-person, three-season tent.");
        Retrieval asTyped = w.retriever.retrieve(typed);
        w.assistant.rewritesTo("How long is the warranty of the Trailhead 2 tent?");
        Retrieval r = w.retriever.retrieve(Wiring.with(typed, SearchMode.VECTOR, true, 0, false));
        assertThat(w.assistant.count(Kind.REWRITE)).isEqualTo(1);
        assertThat(w.assistant.last(Kind.REWRITE).user()).contains("Tell me about the Trailhead 2 tent.").endsWith("Last question: " + FOLLOW_UP);
        assertThat(r.question()).isEqualTo(FOLLOW_UP);
        assertThat(r.searched()).isEqualTo("How long is the warranty of the Trailhead 2 tent?");
        assertThat(r.queries()).containsExactly(r.searched());
        assertThat(w.embeddings.calls.get(w.embeddings.calls.size() - 1)).as("the standalone question is what is embedded").containsExactly(r.searched());
        assertThat(r.helperCalls()).isEqualTo(1);
        assertThat(r.helperInputTokens()).isGreaterThan(0);
        assertThat(r.helperOutputTokens()).isEqualTo(10);
        assertThat(r.steps().get(0).detail()).contains("rewritten");
        assertThat(r.candidates().get(0).section()).isEqualTo("Trailhead 2 tent");
        assertThat(asTyped.candidates().get(0).vectorScore()).as("as typed, the best match is weaker").isLessThan(r.candidates().get(0).vectorScore());
    }

    @Test
    void aRewriteThatReturnsTheQuestionIsReportedAsUnchanged() {
        Retrieval r = w.retriever.retrieve(Wiring.with(Wiring.history(Wiring.northwind("How do I wash my jacket?"), "Hello."), SearchMode.VECTOR, true, 0, false));
        assertThat(r.helperCalls()).isEqualTo(1);
        assertThat(r.searched()).isEqualTo("How do I wash my jacket?");
        assertThat(r.steps().get(0).detail()).contains("unchanged");
    }

    @Test
    void expandSearchesEveryWordingAndMergesTheLists() {
        w.assistant.expandsTo("Is shipping free of charge?\nDo members get free standard delivery?");
        Retrieval r = w.retriever.retrieve(Wiring.with(Wiring.northwind("Is delivery free?"), SearchMode.VECTOR, false, 2, false));
        assertThat(names(r)).containsExactly("expand", "search", "fuse", "select");
        assertThat(r.queries()).containsExactly("Is delivery free?", "Is shipping free of charge?", "Do members get free standard delivery?");
        assertThat(r.embeddingCalls()).isEqualTo(3);
        assertThat(embeddingCalls()).isEqualTo(3);
        assertThat(r.helperCalls()).isEqualTo(1);
        assertThat(w.assistant.last(Kind.EXPAND).system()).contains("2 other wordings");
        assertThat(r.candidates().get(0).fusedRank()).isEqualTo(1);
        assertThat(r.candidates()).extracting(Candidate::section).contains("Summit Club loyalty programme", "Shipping");
        assertThat(r.candidates().stream().map(c -> c.source() + "#" + c.index()).distinct().count()).as("a chunk found by several wordings is listed once").isEqualTo(r.candidates().size());
    }

    @Test
    void anExpandReplyWithNoUsableWordingLeavesTheQuestionAlone() {
        Retrieval r = w.retriever.retrieve(Wiring.with(Wiring.northwind("Is delivery free?"), SearchMode.VECTOR, false, 2, false));
        assertThat(r.queries()).containsExactly("Is delivery free?");
        assertThat(r.helperCalls()).as("the call was still paid for").isEqualTo(1);
        assertThat(names(r)).containsExactly("expand", "search", "select");
        assertThat(r.steps().get(0).detail()).contains("no usable other wording");
    }

    @Test
    void rerankReordersByTheModelsScoresAndDropsWhatScoresTooLow() {
        SearchOptions hybrid = Wiring.with(Wiring.northwind("Is delivery free?"), SearchMode.HYBRID, false, 0, false);
        List<Candidate> before = w.retriever.retrieve(hybrid).candidates();
        assertThat(before.size()).as("two lists of up to 8 give more than 8 different chunks here").isGreaterThan(8);
        int read = 8;                 // app.rag.candidates: the reranker reads the first 8, whatever the search returned
        int promoted = read - 1;      // the model will prefer the one the search put last among them
        List<String> scores = new ArrayList<>();
        for (int i = 0; i < read; i++) scores.add(i == promoted ? "9" : i == 0 ? "4" : "1");
        w.assistant.scores("[" + String.join(", ", scores) + "]");

        Retrieval r = w.retriever.retrieve(Wiring.with(hybrid, SearchMode.HYBRID, false, 0, true));
        assertThat(names(r)).containsExactly("search", "fuse", "rerank", "select");
        assertThat(r.helperCalls()).isEqualTo(1);
        assertThat(w.assistant.last(Kind.RERANK).user()).startsWith("Question: Is delivery free?").contains("\n8. ").doesNotContain("\n9. ");
        List<Candidate> after = r.candidates();
        assertThat(after).hasSameSizeAs(before);
        assertThat(after.get(0).text()).isEqualTo(before.get(promoted).text());
        assertThat(after.get(0).rerankScore()).isEqualTo(9);
        assertThat(after.get(0).number()).isEqualTo(1);
        assertThat(after.get(0).fusedRank()).as("where the search had put it is still shown").isEqualTo(promoted + 1);
        assertThat(after.get(1).text()).as("the search's first choice is second now").isEqualTo(before.get(0).text());
        assertThat(after.get(1).rerankScore()).isEqualTo(4);
        assertThat(after.get(1).number()).isEqualTo(2);
        assertThat(after.subList(2, read)).allSatisfy(c -> {
            assertThat(c.rerankScore()).isEqualTo(1);
            assertThat(c.used()).as("below the minimum of 3").isFalse();
        });
        assertThat(after.subList(read, after.size())).as("beyond the first 8: never read by the model, never used").allSatisfy(c -> {
            assertThat(c.rerankScore()).isNull();
            assertThat(c.used()).isFalse();
        });
        assertThat(r.used()).isEqualTo(2);
        assertThat(r.passages()).extracting(Passage::number).containsExactly(1, 2);
        assertThat(r.steps().get(2).detail()).contains("a different chunk is first now").contains("8 candidate(s) scored; 6 below 3 dropped");
    }

    @Test
    void whenEveryCandidateScoresTooLowNothingIsUsed() {
        SearchOptions o = Wiring.with(Wiring.northwind("How do I wash my jacket?"), SearchMode.VECTOR, false, 0, true);
        int n = w.retriever.retrieve(Wiring.northwind("How do I wash my jacket?")).candidates().size();
        w.assistant.scores("[" + String.join(", ", java.util.Collections.nCopies(n, "0")) + "]");
        Retrieval r = w.retriever.retrieve(o);
        assertThat(r.used()).isZero();
        assertThat(r.candidates()).hasSize(n).allSatisfy(c -> assertThat(c.rerankScore()).isZero());
    }

    @Test
    void anUnreadableRerankReplyKeepsTheSearchOrder() {
        Retrieval plain = w.retriever.retrieve(Wiring.northwind("How do I wash my jacket?"));
        Retrieval r = w.retriever.retrieve(Wiring.with(Wiring.northwind("How do I wash my jacket?"), SearchMode.VECTOR, false, 0, true));
        assertThat(r.helperCalls()).as("the call was still paid for").isEqualTo(1);
        assertThat(r.steps().get(1).detail()).contains("order was kept");
        assertThat(r.candidates()).extracting(Candidate::text).containsExactlyElementsOf(plain.candidates().stream().map(Candidate::text).toList());
        assertThat(r.candidates()).allSatisfy(c -> assertThat(c.rerankScore()).isNull());
        assertThat(r.used()).isEqualTo(plain.used());
    }

    @Test
    void allStagesTogetherAddUpTheirCalls() {
        w.assistant.rewritesTo("How long is the warranty of the Trailhead 2 tent?").expandsTo("Trailhead 2 tent guarantee period");
        SearchOptions all = Wiring.with(Wiring.history(Wiring.northwind(FOLLOW_UP), "Tell me about the Trailhead 2 tent."), SearchMode.HYBRID, true, 1, true);
        Retrieval r = w.retriever.retrieve(all);
        assertThat(names(r)).containsExactly("rewrite", "expand", "search", "fuse", "rerank", "select");
        assertThat(w.assistant.kinds).containsExactly(Kind.REWRITE, Kind.EXPAND, Kind.RERANK);
        assertThat(r.helperCalls()).isEqualTo(3);
        assertThat(r.helperInputTokens()).isEqualTo(101 + 102 + 103);
        assertThat(r.helperOutputTokens()).isEqualTo(30);
        assertThat(r.embeddingCalls()).as("one per wording").isEqualTo(2);
        assertThat(w.assistant.last(Kind.EXPAND).user()).as("the rewritten question is the one expanded").contains("How long is the warranty of the Trailhead 2 tent?");
        assertThat(w.assistant.last(Kind.RERANK).user()).as("and the one the candidates are judged against").startsWith("Question: How long is the warranty of the Trailhead 2 tent?");
    }

    @Test
    void everySearchStaysInsideItsTenantAndASourceFilterNarrowsItFurther() {
        for (SearchMode mode : SearchMode.values()) {
            Retrieval globex = w.retriever.retrieve(new SearchOptions("globex", null, "How many days do I have to return an item for a refund?", List.of(), mode, false, 0, false, 3,
                    Wiring.THRESHOLD));
            assertThat(globex.candidates()).as(mode.wire()).isNotEmpty();
            assertThat(globex.candidates().get(0).text()).contains("14 days");
            assertThat(globex.candidates()).allSatisfy(c -> assertThat(c.text()).doesNotContain("45 days"));
            assertThat(globex.candidates().size()).as("globex owns two chunks").isLessThanOrEqualTo(2);
            Retrieval nobody = w.retriever.retrieve(new SearchOptions("nobody", null, "refund", List.of(), mode, false, 0, false, 3, Wiring.THRESHOLD));
            assertThat(nobody.candidates()).isEmpty();
            Retrieval parts = w.retriever.retrieve(new SearchOptions("northwind", "spare-parts", "Which part fits the tent?", List.of(), mode, false, 0, false, 3, Wiring.THRESHOLD));
            assertThat(parts.candidates()).isNotEmpty().allSatisfy(c -> assertThat(c.source()).isEqualTo("spare-parts"));
        }
    }

    @Test
    void smallPiecesOfOneSectionGoIntoThePromptOnceAsTheirWholeSection() {
        w.ingestion.ingestText("acme", "tent", "## Trailhead 2 tent\nA two-person, three-season tent that weighs 1.9 kg. The tent warranty is 5 years and covers poles, seams and zips. "
                + "Sand and salt damage to the tent are not covered.\n\n## Emberlite stove\nA gas stove that boils one litre in 3 minutes.", "parent-child", 500, 0, 100);
        Retrieval r = w.retriever.retrieve(new SearchOptions("acme", null, "What does the tent warranty cover?", List.of(), SearchMode.VECTOR, false, 0, false, 2, Wiring.THRESHOLD));
        List<Candidate> tent = r.candidates().stream().filter(c -> c.section().equals("Trailhead 2 tent")).toList();
        assertThat(tent.size()).as("several small pieces of the section were found").isGreaterThan(1);
        assertThat(tent).allSatisfy(c -> {
            assertThat(c.number()).as("they share one number").isEqualTo(1);
            assertThat(c.context().length()).isGreaterThan(c.text().length());
        });
        List<Passage> passages = r.passages();
        assertThat(passages.get(0).text()).as("the prompt gets the whole section, once").startsWith("Trailhead 2 tent\nA two-person").endsWith("not covered.");
        assertThat(passages.stream().filter(p -> p.section().equals("Trailhead 2 tent"))).hasSize(1);
        assertThat(r.used()).isEqualTo(passages.size());
    }

    @Test
    void aFailingModelOrStoreIsNotSwallowed() {
        w.assistant.failure = new IllegalStateException("model down");
        assertThatThrownBy(() -> w.retriever.retrieve(Wiring.with(Wiring.northwind("Is delivery free?"), SearchMode.VECTOR, false, 1, false))).hasMessage("model down");
        w.embeddings.failure = new IllegalStateException("embeddings down");
        assertThatThrownBy(() -> w.retriever.retrieve(Wiring.northwind("Is delivery free?"))).hasMessage("embeddings down");
    }
}
