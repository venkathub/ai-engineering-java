package com.aiengineering.rag_basics.infrastructure;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.rag_basics.domain.model.Augmented;
import com.aiengineering.rag_basics.domain.model.GroundedPrompt;
import com.aiengineering.rag_basics.domain.model.Reply;
import com.aiengineering.rag_basics.infrastructure.llm.LlmChatAssistant;
import com.aiengineering.rag_basics.infrastructure.springai.QuestionAnswerAugmenter;
import com.aiengineering.rag_basics.infrastructure.tika.TikaTextExtractor;
import com.aiengineering.rag_basics.infrastructure.vectorstore.ChunkDocuments;
import com.aiengineering.rag_basics.support.FakeEmbeddingModel;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SimpleVectorStore;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The small adapters: the chat model call, the file reader and Spring AI's advisor. */
class AdaptersTest {
    /** Records the request and answers with fixed numbers. */
    private static final class RecordingChat implements LlmChat {
        final List<ChatRequest> requests = new ArrayList<>();
        ChatOutcome outcome = new ChatOutcome("Within 45 days [1].", 321L, 12L, "END_TURN");

        @Override
        public ChatOutcome complete(ChatRequest request) {
            requests.add(request);
            return outcome;
        }
    }

    // ------------------------------------------------------------------ chat

    @Test
    void thePromptIsSentAsSystemTextAndOneUserMessageWithTheAnswerLengthCapped() {
        var chat = new RecordingChat();
        Reply reply = new LlmChatAssistant(chat, 500).reply(new GroundedPrompt("Use the passages.", "<context>...</context>\n\nQuestion: How long?"));
        ChatRequest sent = chat.requests.get(0);
        assertThat(sent.system()).isEqualTo("Use the passages.");
        assertThat(sent.messages()).hasSize(1);
        assertThat(sent.messages().get(0).role()).isEqualTo("user");
        assertThat(sent.messages().get(0).content()).endsWith("Question: How long?");
        assertThat(sent.maxTokens()).isEqualTo(500);
        assertThat(reply).isEqualTo(new Reply("Within 45 days [1].", 321, 12, "end_turn"));
    }

    @Test
    void aPromptWithoutSystemTextAndAnOutcomeWithoutTokenCountsAreHandled() {
        var chat = new RecordingChat();
        chat.outcome = new ChatOutcome("ok", null, null, null);
        Reply reply = new LlmChatAssistant(chat, 500).reply(new GroundedPrompt(null, "question"));
        assertThat(chat.requests.get(0).system()).isNull();
        assertThat(reply).isEqualTo(new Reply("ok", 0, 0, null));
    }

    // ------------------------------------------------------------------ files

    @Test
    void aTextFileIsReadAsItsText() {
        String text = new TikaTextExtractor().extract("Returns within 45 days.\n\nShipping in 3 days.".getBytes(StandardCharsets.UTF_8), "policy.txt");
        assertThat(text).contains("Returns within 45 days.").contains("Shipping in 3 days.");
    }

    private static byte[] file(String name) throws java.io.IOException {
        try (var in = AdaptersTest.class.getResourceAsStream("/files/" + name)) {
            return in.readAllBytes();
        }
    }

    @Test
    void aRealWordFileAndARealPdfAreParsed() throws Exception {
        var reader = new TikaTextExtractor();
        assertThat(reader.extract(file("warranty.docx"), "Warranty Terms.docx")).containsIgnoringCase("warranty");
        assertThat(reader.extract(file("repairs.pdf"), "repairs.pdf")).containsIgnoringCase("repair");
    }

    @Test
    void theBytesMustBeWhatTheNameSaysOrNothingIsParsed() throws Exception {
        var reader = new TikaTextExtractor();
        var zipped = new java.io.ByteArrayOutputStream();
        try (var zip = new java.util.zip.ZipOutputStream(zipped)) {
            zip.putNextEntry(new java.util.zip.ZipEntry("inside.txt"));
            zip.write("text hidden in an archive".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        byte[] archive = zipped.toByteArray();
        assertThatThrownBy(() -> reader.extract(archive, "notes.docx")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a .docx document");
        assertThatThrownBy(() -> reader.extract(archive, "notes.pdf")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a .pdf document");
        assertThatThrownBy(() -> reader.extract(archive, "notes.txt")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("UTF-8");
        assertThatThrownBy(() -> reader.extract(file("warranty.docx"), "warranty.pdf")).hasMessageContaining("not a .pdf document");
        assertThatThrownBy(() -> reader.extract(archive, "tool.exe")).hasMessageContaining("File type must be one of");
        assertThat(reader.extract("\uFEFF# Title\n<b>kept as text</b>".getBytes(StandardCharsets.UTF_8), "page.md")).isEqualTo("# Title\n<b>kept as text</b>");
    }

    @Test
    void aDatabaseFailureBecomesOneFixedSentenceWithoutTheDriversDetails() {
        var jdbc = org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class, invocation -> {
            throw new org.springframework.dao.DataAccessResourceFailureException("Connection to localhost:5432 refused; SELECT ... FROM rag_basics_chunks");
        });
        var store = new com.aiengineering.rag_basics.infrastructure.vectorstore.PgVectorChunkStore(null, jdbc, "rag_basics_chunks");
        assertThatThrownBy(store::documents).isInstanceOf(IllegalStateException.class).hasMessageContaining("vector database")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("5432").doesNotContain("SELECT").doesNotContain("rag_basics_chunks"));
        assertThatThrownBy(() -> store.chunks("refunds")).hasMessageContaining("vector database");
    }

    @Test
    void aFileWithoutTextOrThatIsNotWhatItsNameSaysIsABadRequestWithoutParserDetails() {
        var reader = new TikaTextExtractor();
        assertThatThrownBy(() -> reader.extract(" \n\t ".getBytes(StandardCharsets.UTF_8), "blank.txt")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No text was found");
        byte[] notAPdf = "%PDF-1.7 this is not really a pdf".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> reader.extract(notAPdf, "broken.pdf")).isInstanceOf(IllegalArgumentException.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("Exception").doesNotContain("org.apache"));
    }

    // ------------------------------------------------------------------ Spring AI's advisor

    @Test
    void theAdvisorSearchesTheStoreAndPastesWhatItFindsIntoItsOwnTemplate() {
        var embeddings = new FakeEmbeddingModel();
        var vectors = SimpleVectorStore.builder(embeddings).build();
        vectors.add(List.of(new Document("11111111-1111-1111-1111-111111111111", "Return an item within 45 days for a refund.", Map.of("source", "refunds", "index", 1)),
                new Document("22222222-2222-2222-2222-222222222222", "Shipping takes 3 days.", Map.of("source", "shipping", "index", 4))));
        var augmenter = new QuestionAnswerAugmenter(vectors);

        Augmented found = augmenter.augment("How do I return an item?", 4, 0.25);
        assertThat(found.retrieved()).hasSize(1);
        assertThat(found.retrieved().get(0).chunk().source()).isEqualTo("refunds");
        assertThat(found.retrieved().get(0).chunk().index()).isEqualTo(1);
        assertThat(found.retrieved().get(0).score()).isGreaterThan(0.25);
        assertThat(found.prompt()).startsWith("How do I return an item?").contains("Return an item within 45 days for a refund.").doesNotContain("Shipping takes");

        assertThat(augmenter.augment("How do I return an item?", 4, 0.0).retrieved()).as("the threshold reaches the advisor").hasSize(2);
        assertThat(augmenter.augment("How do I return an item?", 1, 0.0).retrieved()).as("so does top-k").hasSize(1);
        Augmented nothing = augmenter.augment("Which planet is largest?", 4, 0.25);
        assertThat(nothing.retrieved()).isEmpty();
        assertThat(nothing.prompt()).as("the advisor still builds a prompt, with an empty context; the service decides not to send it").startsWith("Which planet is largest?");
    }

    @Test
    void aDocumentWithoutThisModulesMetadataStillBecomesAChunk() {
        var chunk = ChunkDocuments.toChunk(new Document("33333333-3333-3333-3333-333333333333", "text", Map.of()));
        assertThat(chunk.source()).isEqualTo("null");
        assertThat(chunk.index()).isZero();
        assertThat(ChunkDocuments.toScored(new Document("44444444-4444-4444-4444-444444444444", "text", Map.of())).score()).as("no score given").isZero();
    }
}
