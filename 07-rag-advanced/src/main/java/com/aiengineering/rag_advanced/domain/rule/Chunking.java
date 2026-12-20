package com.aiengineering.rag_advanced.domain.rule;

import com.aiengineering.rag_advanced.domain.model.Chunk;
import com.aiengineering.rag_advanced.domain.model.ChunkOptions;
import com.aiengineering.rag_advanced.domain.model.ChunkStrategy;
import com.aiengineering.rag_advanced.domain.model.Piece;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Rule</b>: the three ways this module cuts a document (see {@link ChunkStrategy}).
 * <ul>
 *   <li><b>Fixed</b> cuts by size ({@link Chunker}). A cut can fall between a heading and its text, and a piece does not say what it belongs to.</li>
 *   <li><b>Headings</b> reads Markdown headings ({@code # Title}). Each section becomes one piece, or several when it is longer than
 *       the chunk size. The heading is written at the top of every piece: "The warranty is 5 years" matches few questions,
 *       "Trailhead 2 tent. The warranty is 5 years" matches the right one.</li>
 *   <li><b>Parent-child</b> cuts each of those pieces again into small ones. The small piece gets the vector; the piece it came from
 *       (the parent) is kept beside it as its {@code context} and is what the model reads. Storage grows, because every child
 *       carries its parent's text.</li>
 * </ul>
 * A text without headings is one section with an empty title, so the last two strategies still work on it.
 */
public final class Chunking {
    /**
     * A heading is put on top of every piece of its section, so its length is limited. A longer line that starts with {@code #} is
     * ordinary text: otherwise one endless "heading" would be embedded again with every piece.
     */
    public static final int TITLE_MAX = 120;

    private Chunking() {}

    /** A heading and the text under it. */
    public record Section(String title, String body) {}

    public static List<Piece> split(String text, ChunkStrategy strategy, ChunkOptions options, int childSize) {
        List<Piece> pieces = new ArrayList<>();
        if (strategy == ChunkStrategy.FIXED) {
            for (Chunk c : Chunker.split(text, options)) pieces.add(new Piece(pieces.size() + 1, "", c.text(), c.text()));
            return pieces;
        }
        for (Section section : sections(text)) {
            for (Chunk part : Chunker.split(section.body(), options)) {
                String parent = titled(section.title(), part.text());
                if (strategy == ChunkStrategy.HEADINGS) {
                    pieces.add(new Piece(pieces.size() + 1, section.title(), parent, parent));
                } else {
                    for (Chunk child : Chunker.split(part.text(), new ChunkOptions(childSize, 0))) {
                        pieces.add(new Piece(pieces.size() + 1, section.title(), titled(section.title(), child.text()), parent));
                    }
                }
            }
        }
        return pieces;
    }

    /** The text cut at its headings. Text before the first heading is a section with an empty title; a heading with nothing under it is dropped. */
    public static List<Section> sections(String text) {
        List<Section> sections = new ArrayList<>();
        String title = "";
        StringBuilder body = new StringBuilder();
        for (String line : text.split("\\R", -1)) {
            String heading = heading(line);
            if (heading != null) {
                if (!body.toString().isBlank()) sections.add(new Section(title, body.toString().strip()));
                title = heading;
                body.setLength(0);
            } else {
                body.append(line).append('\n');
            }
        }
        if (!body.toString().isBlank()) sections.add(new Section(title, body.toString().strip()));
        return sections;
    }

    /**
     * The title when the line is a Markdown heading (one to six {@code #}, a space or tab, then text; closing {@code #} marks are
     * dropped), otherwise null. Read character by character on purpose: a pattern for this backtracks badly on a line that holds a
     * long run of spaces, and the line comes from whoever sends the text.
     */
    static String heading(String line) {
        int marks = 0;
        while (marks < line.length() && line.charAt(marks) == '#') marks++;
        if (marks < 1 || marks > 6 || marks == line.length()) return null;
        char after = line.charAt(marks);
        if (after != ' ' && after != '\t') return null;
        String title = line.substring(marks).strip();
        int end = title.length();
        while (end > 0 && title.charAt(end - 1) == '#') end--;
        if (end < title.length() && (end == 0 || Character.isWhitespace(title.charAt(end - 1)))) title = title.substring(0, end).strip();   // "## Tent ##", not "## C#"
        return title.isEmpty() || title.length() > TITLE_MAX ? null : title;
    }

    private static String titled(String title, String text) {
        return title.isEmpty() ? text : title + "\n" + text;
    }
}
