package com.aiengineering.rag_advanced.domain.rule;

import com.aiengineering.rag_advanced.domain.model.Chunk;
import com.aiengineering.rag_advanced.domain.model.ChunkOptions;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Rule</b>: cuts a text into chunks.
 * <ul>
 *   <li><b>Why chunk at all</b>: one vector stands for one whole chunk. A vector for a 20-page document is an average of everything in it and
 *       matches no question well; a vector for one paragraph matches the question that paragraph answers.</li>
 *   <li><b>Size</b>: too small and a chunk loses the words that give it meaning ("within 30 days" without "refund"); too large and one chunk
 *       mixes several topics, and more text than needed is sent to the model with every answer.</li>
 *   <li><b>Where to cut</b>: never in the middle of a thought if it can be helped. The cut goes to the last paragraph break in the second
 *       half of the window, else the last line break, else the last sentence end, else the last space; only a text with none of these is
 *       cut at the size limit.</li>
 *   <li><b>Overlap</b>: the next chunk starts a little before the previous one ended (moved forward to a word start), so a sentence that
 *       falls on a boundary is whole in at least one chunk. Overlap costs storage and embedding tokens.</li>
 * </ul>
 * Sizes are in characters, not tokens: a character count needs no tokenizer and is exact to reason about. Roughly four characters make a token.
 */
public final class Chunker {
    private Chunker() {}

    public static List<Chunk> split(String text, ChunkOptions options) {
        int size = options.size();
        int overlap = options.overlap();
        List<Chunk> chunks = new ArrayList<>();
        int pos = 0;
        int length = text.length();
        while (pos < length) {
            int end = Math.min(pos + size, length);
            if (end < length) end = betweenCharacters(text, cut(text, pos, end), false);
            String piece = text.substring(pos, end).strip();
            if (!piece.isEmpty()) chunks.add(new Chunk(chunks.size() + 1, piece, pos, end));
            if (end >= length) break;
            int next = wordStart(text, Math.max(end - overlap, pos + 1), end);
            pos = betweenCharacters(text, Math.max(next, pos + 1), true);   // always moves forward, whatever the text looks like
        }
        return chunks;
    }

    /** The best place to end a chunk that would otherwise end at {@code limit}: looked for in the second half of the window only. */
    private static int cut(String text, int from, int limit) {
        int earliest = from + (limit - from) / 2;
        int at = lastIndex(text, "\n\n", earliest, limit);
        if (at < 0) at = lastIndex(text, "\n", earliest, limit);
        if (at < 0) at = Math.max(lastIndex(text, ". ", earliest, limit), Math.max(lastIndex(text, "? ", earliest, limit), lastIndex(text, "! ", earliest, limit)));
        if (at < 0) at = lastIndex(text, " ", earliest, limit);
        return at < 0 ? limit : at;
    }

    /** The position just after the last {@code mark} that ends at or before {@code limit} and starts at or after {@code earliest}; -1 if none. */
    private static int lastIndex(String text, String mark, int earliest, int limit) {
        int at = text.lastIndexOf(mark, limit - mark.length());
        return at >= earliest ? at + mark.length() : -1;
    }

    /** Moves a start position forward to the beginning of a word, so an overlapping chunk does not start in the middle of one. */
    private static int wordStart(String text, int from, int limit) {
        if (from <= 0 || Character.isWhitespace(text.charAt(from - 1))) return from;
        int i = from;
        while (i < limit && !Character.isWhitespace(text.charAt(i))) i++;
        while (i < limit && Character.isWhitespace(text.charAt(i))) i++;
        return i < limit ? i : from;   // one long word: start inside it after all
    }

    /**
     * An emoji and some other characters take two Java {@code char}s. A cut between the two would leave half a character on each side,
     * so such a position is moved by one: forward for a start, back for an end.
     */
    private static int betweenCharacters(String text, int at, boolean forward) {
        boolean insidePair = at > 0 && at < text.length() && Character.isHighSurrogate(text.charAt(at - 1)) && Character.isLowSurrogate(text.charAt(at));
        if (!insidePair) return at;
        return forward ? at + 1 : at - 1;
    }
}
