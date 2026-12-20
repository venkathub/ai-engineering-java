package com.aiengineering.rag_advanced.domain;

import com.aiengineering.rag_advanced.domain.model.ChunkOptions;
import com.aiengineering.rag_advanced.domain.model.ChunkStrategy;
import com.aiengineering.rag_advanced.domain.model.Piece;
import com.aiengineering.rag_advanced.domain.rule.Chunking;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChunkingTest {
    private static final String DOC = """
            # Products

            Intro line before any section.

            ## Trailhead 2 tent
            A two-person, three-season tent that weighs 1.9 kg. The warranty is 5 years and covers poles, seams and zips. Sand and salt damage are not covered.

            ## Emberlite stove ##
            A gas stove that boils one litre in 3 minutes. The warranty is 2 years and covers the burner and the valve.

            ## Empty section
            """;
    private static final ChunkOptions WIDE = new ChunkOptions(500, 50);

    @Test
    void theTextIsCutAtItsHeadingsAndAHeadingWithNothingUnderItIsDropped() {
        List<Chunking.Section> sections = Chunking.sections(DOC);
        assertThat(sections).extracting(Chunking.Section::title).containsExactly("Products", "Trailhead 2 tent", "Emberlite stove");
        assertThat(sections.get(0).body()).isEqualTo("Intro line before any section.");
        assertThat(sections.get(2).body()).startsWith("A gas stove").endsWith("the valve.");
        assertThat(Chunking.sections("No heading at all.\nSecond line.")).containsExactly(new Chunking.Section("", "No heading at all.\nSecond line."));
        assertThat(Chunking.sections("#hashtag is not a heading")).extracting(Chunking.Section::title).containsExactly("");
    }

    @Test
    void headingsGiveOnePiecePerSectionWithTheHeadingOnTop() {
        List<Piece> pieces = Chunking.split(DOC, ChunkStrategy.HEADINGS, WIDE, 200);
        assertThat(pieces).hasSize(3);
        assertThat(pieces).extracting(Piece::index).containsExactly(1, 2, 3);
        assertThat(pieces.get(1).section()).isEqualTo("Trailhead 2 tent");
        assertThat(pieces.get(1).text()).startsWith("Trailhead 2 tent\nA two-person").contains("5 years");
        assertThat(pieces).allSatisfy(p -> assertThat(p.context()).as("what is searched is what the model reads").isEqualTo(p.text()));
    }

    @Test
    void aSectionLongerThanTheChunkSizeBecomesSeveralPiecesThatAllCarryTheHeading() {
        List<Piece> pieces = Chunking.split(DOC, ChunkStrategy.HEADINGS, new ChunkOptions(100, 0), 100);
        List<Piece> tent = pieces.stream().filter(p -> p.section().equals("Trailhead 2 tent")).toList();
        assertThat(tent.size()).isGreaterThan(1);
        assertThat(tent).allSatisfy(p -> assertThat(p.text()).startsWith("Trailhead 2 tent\n"));
    }

    @Test
    void parentChildSearchesSmallPiecesAndKeepsTheWholeSectionAsTheirContext() {
        List<Piece> pieces = Chunking.split(DOC, ChunkStrategy.PARENT_CHILD, WIDE, 100);
        List<Piece> tent = pieces.stream().filter(p -> p.section().equals("Trailhead 2 tent")).toList();
        assertThat(tent.size()).as("the section is cut into small pieces").isGreaterThan(1);
        assertThat(tent).allSatisfy(p -> {
            assertThat(p.text()).as("each small piece still says what it is about").startsWith("Trailhead 2 tent\n");
            assertThat(p.text().length()).isLessThan(p.context().length());
            assertThat(p.context()).as("the context is the whole section").startsWith("Trailhead 2 tent\nA two-person").endsWith("not covered.");
        });
        assertThat(tent.stream().map(Piece::context).distinct()).hasSize(1);
        assertThat(tent.stream().filter(p -> p.text().contains("5 years")).count()).as("the fact is in one small piece, not in all of them").isEqualTo(1);
        assertThat(pieces).extracting(Piece::index).as("numbered through the whole document").startsWith(1, 2, 3);
    }

    @Test
    void fixedIgnoresHeadingsAndATextWithoutHeadingsStillWorksWithEveryStrategy() {
        List<Piece> fixed = Chunking.split(DOC, ChunkStrategy.FIXED, WIDE, 200);
        assertThat(fixed).hasSize(1);
        assertThat(fixed.get(0).section()).isEmpty();
        assertThat(fixed.get(0).text()).as("the heading marks are just text to it").contains("## Trailhead 2 tent");
        String plain = "One sentence about refunds. Another sentence about shipping.";
        for (ChunkStrategy s : ChunkStrategy.values()) {
            List<Piece> pieces = Chunking.split(plain, s, WIDE, 200);
            assertThat(pieces).as(s.wire()).hasSize(1);
            assertThat(pieces.get(0).text()).isEqualTo(plain);
        }
        assertThat(Chunking.split("# Only a title", ChunkStrategy.HEADINGS, WIDE, 200)).isEmpty();
    }

    @Test
    void theStrategyNamesAreParsedAndAnUnknownOneIsRefused() {
        assertThat(ChunkStrategy.names()).containsExactly("fixed", "headings", "parent-child");
        assertThat(ChunkStrategy.parse("parent-child", ChunkStrategy.FIXED)).isEqualTo(ChunkStrategy.PARENT_CHILD);
        assertThat(ChunkStrategy.parse(null, ChunkStrategy.HEADINGS)).isEqualTo(ChunkStrategy.HEADINGS);
        assertThat(ChunkStrategy.parse(" ", ChunkStrategy.FIXED)).isEqualTo(ChunkStrategy.FIXED);
        assertThatThrownBy(() -> ChunkStrategy.parse("semantic", ChunkStrategy.FIXED)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("parent-child");
    }
}
