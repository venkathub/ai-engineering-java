package com.aiengineering.rag_advanced.domain;

import com.aiengineering.rag_advanced.domain.model.Chunk;
import com.aiengineering.rag_advanced.domain.model.ChunkOptions;
import com.aiengineering.rag_advanced.domain.rule.Chunker;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChunkerTest {
    private static final String TEXT = """
            Refunds are possible within 45 days. The money goes back to the card you paid with.

            Shipping takes three to five business days. Express shipping takes one day and costs twelve euros.

            Passwords are reset from the sign-in page. The link in the email is valid for thirty minutes.""".strip();

    @Test
    void aShortTextIsOneChunk() {
        List<Chunk> chunks = Chunker.split("One short sentence.", new ChunkOptions(500, 50));
        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0)).isEqualTo(new Chunk(1, "One short sentence.", 0, 19));
    }

    @Test
    void theCutPrefersAParagraphBreakToTheSizeLimit() {
        List<Chunk> chunks = Chunker.split(TEXT, new ChunkOptions(120, 0));
        assertThat(chunks).hasSize(3);
        assertThat(chunks.get(0).text()).startsWith("Refunds").endsWith("paid with.");
        assertThat(chunks.get(1).text()).startsWith("Shipping").endsWith("twelve euros.");
        assertThat(chunks.get(2).text()).startsWith("Passwords").endsWith("thirty minutes.");
    }

    @Test
    void withoutAParagraphBreakTheCutGoesToASentenceEndThenToASpace() {
        String sentences = "Alpha beta gamma delta epsilon zeta. Eta theta iota kappa lambda mu nu xi omicron pi rho sigma tau.";
        List<Chunk> bySentence = Chunker.split(sentences, new ChunkOptions(60, 0));
        assertThat(bySentence.get(0).text()).isEqualTo("Alpha beta gamma delta epsilon zeta.");
        String words = "alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi omicron pi rho sigma tau upsilon";
        for (Chunk c : Chunker.split(words, new ChunkOptions(30, 0))) {
            assertThat(words).as("no word is cut in half").containsPattern("(^| )" + c.text() + "( |$)");
        }
    }

    @Test
    void noChunkIsLongerThanTheSizeAndNothingIsLost() {
        for (int size : new int[]{100, 150, 300}) {
            for (int overlap : new int[]{0, 20, 50}) {
                List<Chunk> chunks = Chunker.split(TEXT, new ChunkOptions(size, overlap));
                int covered = 0;
                for (Chunk c : chunks) {
                    assertThat(c.text().length()).as("size %d overlap %d", size, overlap).isLessThanOrEqualTo(size);
                    assertThat(c.start()).as("no gap before chunk %d", c.index()).isLessThanOrEqualTo(covered);
                    assertThat(TEXT.substring(c.start(), c.end()).strip()).isEqualTo(c.text());
                    covered = Math.max(covered, c.end());
                }
                assertThat(covered).as("the last chunk reaches the end").isEqualTo(TEXT.length());
                for (int i = 0; i < chunks.size(); i++) assertThat(chunks.get(i).index()).isEqualTo(i + 1);
            }
        }
    }

    @Test
    void overlapRepeatsTheEndOfOneChunkAtTheStartOfTheNextFromAWordStart() {
        String words = "alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi omicron pi rho sigma tau upsilon phi chi psi omega";
        List<Chunk> plain = Chunker.split(words, new ChunkOptions(100, 0));
        List<Chunk> overlapping = Chunker.split(words, new ChunkOptions(100, 30));
        assertThat(plain.get(1).start()).as("without overlap the next chunk starts where the last ended").isEqualTo(plain.get(0).end());
        Chunk first = overlapping.get(0);
        Chunk second = overlapping.get(1);
        assertThat(second.start()).isLessThan(first.end());
        assertThat(first.end() - second.start()).as("at most the overlap asked for").isLessThanOrEqualTo(30);
        String shared = words.substring(second.start(), first.end()).strip();
        assertThat(first.text()).endsWith(shared);
        assertThat(second.text()).startsWith(shared);
        assertThat(words.charAt(second.start() - 1)).as("the overlap starts at a word start").isEqualTo(' ');
    }

    @Test
    void aTextWithNowhereToCutIsCutAtTheLimitAndAlwaysMovesForward() {
        String solid = "x".repeat(1000);
        List<Chunk> chunks = Chunker.split(solid, new ChunkOptions(100, 50));
        assertThat(chunks.size()).isBetween(10, 20);
        assertThat(chunks.get(chunks.size() - 1).end()).isEqualTo(1000);
        for (int i = 1; i < chunks.size(); i++) assertThat(chunks.get(i).start()).isGreaterThan(chunks.get(i - 1).start());
        assertThat(Chunker.split("   \n\n   ", new ChunkOptions(100, 0))).as("blank text gives no chunk").isEmpty();
    }

    @Test
    void aCharacterMadeOfTwoCharsIsNeverCutInHalf() {
        String emoji = "\uD83D\uDE00";
        List<Chunk> chunks = Chunker.split("a" + emoji.repeat(200), new ChunkOptions(100, 25));   // no space anywhere: every cut is at the size limit
        assertThat(chunks.size()).isGreaterThan(3);
        for (Chunk c : chunks) {
            assertThat(Character.isLowSurrogate(c.text().charAt(0))).as("chunk %d starts with a whole character", c.index()).isFalse();
            assertThat(Character.isHighSurrogate(c.text().charAt(c.text().length() - 1))).as("chunk %d ends with a whole character", c.index()).isFalse();
        }
    }
}
