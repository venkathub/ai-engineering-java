package com.aiengineering.rag_advanced.infrastructure;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.rag_advanced.domain.model.GroundedPrompt;
import com.aiengineering.rag_advanced.domain.model.Reply;
import com.aiengineering.rag_advanced.domain.model.StoredChunk;
import com.aiengineering.rag_advanced.infrastructure.llm.LlmChatAssistant;
import com.aiengineering.rag_advanced.infrastructure.vectorstore.ChunkDocuments;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The small adapters: the chat model call and the translation to Spring AI's document. */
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

    @Test
    void aChunkBecomesADocumentWhoseMetadataCarriesTenantSourceAndContextAndComesBackUnchanged() {
        StoredChunk child = new StoredChunk("id-1", "acme", "tent", 3, "Trailhead", "The warranty is 5 years.", "A tent. The warranty is 5 years. Sand is not covered.");
        Document d = ChunkDocuments.toDocument(child);
        assertThat(d.getId()).isEqualTo("id-1");
        assertThat(d.getText()).as("what is embedded and searched").isEqualTo("The warranty is 5 years.");
        assertThat(d.getMetadata()).containsEntry("tenant", "acme").containsEntry("source", "tent").containsEntry("index", 3).containsEntry("section", "Trailhead")
                .containsEntry("context", child.context());
        assertThat(ChunkDocuments.toChunk(d)).isEqualTo(child);

        StoredChunk plain = new StoredChunk("id-2", "acme", "tent", 1, "", "Whole text.", "Whole text.");
        assertThat(ChunkDocuments.toDocument(plain).getMetadata()).as("the text is not stored twice").doesNotContainKey("context");
        assertThat(ChunkDocuments.toChunk(ChunkDocuments.toDocument(plain))).isEqualTo(plain);
    }

    @Test
    void aDocumentFromElsewhereWithoutThisModulesMetadataStillReads() {
        StoredChunk c = ChunkDocuments.toChunk(new Document("x", "Some text.", Map.of()));
        assertThat(c).isEqualTo(new StoredChunk("x", "", "", 0, "", "Some text.", "Some text."));
        assertThat(ChunkDocuments.toScored(new Document("x", "Some text.", Map.of())).score()).isZero();
    }

    /** Spring AI's advisor fails on two equal queries, and a model may well return the question itself as a "new" wording. */
    @Test
    void theFrameworkExpanderNeverHandsOverTheSameWordingTwice() {
        var q = java.util.List.of(new org.springframework.ai.rag.Query("How long is the warranty?"), new org.springframework.ai.rag.Query(" how long is the WARRANTY? "),
                new org.springframework.ai.rag.Query("Warranty period?"), new org.springframework.ai.rag.Query("Warranty period?"));
        assertThat(com.aiengineering.rag_advanced.infrastructure.springai.ModularRagAugmenter.distinct(q)).extracting(org.springframework.ai.rag.Query::text)
                .containsExactly("How long is the warranty?", "Warranty period?");
    }
}
