package com.aiengineering.rag_basics.infrastructure.tika;

import com.aiengineering.rag_basics.domain.port.TextExtractor;
import com.aiengineering.rag_basics.domain.rule.Inputs;
import org.apache.tika.Tika;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * <b>Adapter</b>: reads the text out of an uploaded file. A PDF or Word file goes through Apache Tika (Spring AI's
 * {@link TikaDocumentReader}); a text or Markdown file is simply decoded.
 * <ul>
 *   <li><b>What you get</b>: the text only. Layout, tables, images and page numbers are lost; a scanned PDF has no text at all.</li>
 *   <li><b>An upload is untrusted input</b>: the parser reads a file somebody else made. The size is limited before it gets here.</li>
 *   <li><b>The name is not believed</b>: Tika picks its parser from the bytes, not from the file name, and it has parsers for archives,
 *       spreadsheets, mail and much more. So the bytes are checked first: a ".pdf" must really be a PDF and a ".docx" a Word document,
 *       or nothing is parsed. Otherwise a renamed zip file would be unpacked here.</li>
 *   <li><b>Text files never reach a parser</b>: they must be valid UTF-8 and are used as they are.</li>
 *   <li><b>Failures say little</b>: any parsing failure becomes a plain "could not be read" (400) without the parser's own message.</li>
 * </ul>
 */
@Component
public class TikaTextExtractor implements TextExtractor {
    /** What the bytes of each parsed file type must be detected as. */
    private static final Map<String, String> MEDIA_TYPES = Map.of(
            "pdf", "application/pdf",
            "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");

    private static final Tika DETECTOR = new Tika();   // loading its type tables takes a moment, so once for the whole app

    @Override
    public String extract(byte[] content, String filename) {
        String type = Inputs.fileType(filename);
        String text = MEDIA_TYPES.containsKey(type) ? parsed(content, filename, type) : decoded(content);
        if (text.isBlank()) throw new IllegalArgumentException("No text was found in the file. A scanned document has pictures of text, not text.");
        return text.strip();
    }

    private String parsed(byte[] content, String filename, String type) {
        List<Document> parts;
        try {
            if (!MEDIA_TYPES.get(type).equals(DETECTOR.detect(content))) {
                throw new IllegalArgumentException("The content of the file is not a ." + type + " document.");
            }
            parts = new TikaDocumentReader(new NamedBytes(content, filename)).get();
        } catch (IllegalArgumentException wrongType) {
            throw wrongType;
        } catch (RuntimeException unreadable) {
            throw new IllegalArgumentException("The file could not be read as a document.");
        }
        return parts.stream().map(Document::getText).filter(t -> t != null && !t.isBlank()).collect(Collectors.joining("\n\n"));
    }

    private static String decoded(byte[] content) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content)).toString();
            return text.startsWith("\uFEFF") ? text.substring(1) : text;   // a byte order mark some editors put first
        } catch (CharacterCodingException notText) {
            throw new IllegalArgumentException("A text file must be plain text in UTF-8.");
        }
    }

    /** Gives the bytes a name, which Spring AI's reader records as the document's source. Tika itself does not look at it. */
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
