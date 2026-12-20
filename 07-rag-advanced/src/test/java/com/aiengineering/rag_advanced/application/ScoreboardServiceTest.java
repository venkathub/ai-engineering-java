package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.Candidate;
import com.aiengineering.rag_advanced.domain.model.ScoreDetail;
import com.aiengineering.rag_advanced.domain.model.ScoreRow;
import com.aiengineering.rag_advanced.domain.model.Scoreboard;
import com.aiengineering.rag_advanced.support.ScriptedAssistant.Kind;
import com.aiengineering.rag_advanced.support.Wiring;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScoreboardServiceTest {
    private final Wiring w = new Wiring();

    private static Candidate candidate(String context) {
        return new Candidate(0, "s", 1, "", context, context, null, null, null, null, null, null, null);
    }

    @Test
    void itNeedsTheSampleDocuments() {
        assertThatThrownBy(() -> w.scoreboard.run(false)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("/documents/sample");
        assertThat(w.embeddings.calls).isEmpty();
    }

    @Test
    void theRankIsThePlaceOfTheFirstCandidateThatHoldsTheExpectedText() {
        List<Candidate> found = List.of(candidate("Shipping takes 3 days."), candidate("Refunds within 45 days."), candidate("Also 45 days."));
        assertThat(ScoreboardService.rankOf(found, "45 days")).isEqualTo(2);
        assertThat(ScoreboardService.rankOf(found, "3 days")).isEqualTo(1);
        assertThat(ScoreboardService.rankOf(found, "5 years")).isZero();
        assertThat(ScoreboardService.rankOf(List.of(), "x")).isZero();
    }

    @Test
    void theThreeFreeTechniquesAreScoredOnTheSameTenQuestionsWithoutAChatCall() {
        w.withSample();
        int before = w.embeddings.calls.size();
        Scoreboard board = w.scoreboard.run(false);
        assertThat(board.rows()).extracting(ScoreRow::technique).containsExactly("vector", "keyword", "hybrid");
        assertThat(board.rows()).allSatisfy(row -> {
            assertThat(row.questions()).isEqualTo(10);
            assertThat(row.chatCalls()).isZero();
            assertThat(row.hitAt1()).isBetween(0, row.hitAt3());
            assertThat(row.hitAt3()).isBetween(0, 10);
            assertThat(row.meanReciprocal()).isBetween(row.hitAt1() / 10.0 - 0.001, 1.0);
        });
        assertThat(w.assistant.prompts).isEmpty();
        assertThat(w.embeddings.calls.size() - before).as("vector and hybrid embed each question once; keyword embeds nothing").isEqualTo(20);
        assertThat(board.details()).hasSize(10);
        ScoreDetail code = board.details().get(0);
        assertThat(code.question()).isEqualTo("How much is NW-3717?");
        assertThat(code.expect()).isEqualTo("NW-3717");
        assertThat(code.rank()).containsOnlyKeys("vector", "keyword", "hybrid");
        assertThat(code.rank().get("keyword")).as("an exact code is what keyword search is for").isEqualTo(1);
        ScoreRow hybrid = board.rows().get(2);
        long first = board.details().stream().filter(d -> d.rank().get("hybrid") == 1).count();
        long top3 = board.details().stream().filter(d -> d.rank().get("hybrid") >= 1 && d.rank().get("hybrid") <= 3).count();
        assertThat(hybrid.hitAt1()).as("the row is the sum of the details").isEqualTo((int) first);
        assertThat(hybrid.hitAt3()).isEqualTo((int) top3);
        double mrr = board.details().stream().mapToDouble(d -> d.rank().get("hybrid") == 0 ? 0 : 1.0 / d.rank().get("hybrid")).sum() / 10;
        assertThat(hybrid.meanReciprocal()).isEqualTo(Math.round(mrr * 1000) / 1000.0);
    }

    @Test
    void withTheModelTwoMoreRowsAppearAndTheirChatCallsAreCounted() {
        w.withSample();
        Scoreboard board = w.scoreboard.run(true);
        assertThat(board.rows()).extracting(ScoreRow::technique).containsExactly("vector", "keyword", "hybrid", "hybrid + rewrite", "hybrid + rewrite + rerank");
        assertThat(board.rows().get(3).chatCalls()).as("only the one follow-up question has history to rewrite").isEqualTo(1);
        assertThat(board.rows().get(4).chatCalls()).as("that rewrite plus one rerank per question").isEqualTo(11);
        assertThat(w.assistant.count(Kind.REWRITE)).isEqualTo(2);
        assertThat(w.assistant.count(Kind.RERANK)).isEqualTo(10);
        assertThat(w.assistant.count(Kind.ANSWER)).as("retrieval only: no answer is written").isZero();
        assertThat(board.details().get(0).rank()).containsOnlyKeys("vector", "keyword", "hybrid", "hybrid + rewrite", "hybrid + rewrite + rerank");
    }
}
