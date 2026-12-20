package com.aiengineering.rag_basics.infrastructure.tika;

import com.aiengineering.rag_basics.domain.port.TextExtractor;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

/**
 * <b>Adapter</b>: reads the text out of an uploaded file with Apache Tika, through Spring AI's {@link TikaDocumentReader}.
 * <ul>
 *   <li><b>What you get</b>: the text only. Layout, tables, images and page numbers are lost; a scanned PDF has no text at all.</li>
 *   <li><b>An upload is untrusted input</b>: the parser reads a file somebody else made. The size is limited before it gets here, the type
 *       is checked by name, and any parsing failure becomes a plain "could not be read" (400) without the parser's own message.</li>
 * </ul>
 */
@Component
public class TikaTextExtractor implements TextExtractor {
    @Override
    public String extract(byte[] content, String filename) {
        List<Document> parts;
        try {
            parts = new TikaDocumentReader(new NamedBytes(content, filename)).get();
        } catch (RuntimeException unreadable) {
            throw new IllegalArgumentException("The file could not be read as a document.");
        }
        String text = parts.stream().map(Document::getText).filter(t -> t != null && !t.isBlank()).collect(Collectors.joining("\n\n")).strip();
        if (text.isEmpty()) throw new IllegalArgumentException("No text was found in the file. A scanned document has pictures of text, not text.");
        return text;
    }

    /** Tika uses the file name as a hint for the format. */
    private static final class NamedBytes extends ByteArrayResource {
        private final String filename;

        NamedBytes(byte[] content, String filename) {
            super(content);
            this.filename = filename;
        }

        @Override
        public String getFilename() {
            return filename;
        }
    }
}
