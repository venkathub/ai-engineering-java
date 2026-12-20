package com.aiengineering.rag_basics.support;

import com.aiengineering.rag_basics.application.IngestionService;
import com.aiengineering.rag_basics.application.RagDefaults;
import com.aiengineering.rag_basics.application.RagService;
import com.aiengineering.rag_basics.application.Retriever;
import com.aiengineering.rag_basics.application.CitationChecker;
import com.aiengineering.rag_basics.application.PromptAssembler;
import com.aiengineering.rag_basics.application.Splitter;
import com.aiengineering.rag_basics.infrastructure.springai.QuestionAnswerAugmenter;
import com.aiengineering.rag_basics.infrastructure.tika.TikaTextExtractor;
import com.aiengineering.rag_basics.infrastructure.vectorstore.InMemoryChunkStore;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;

/**
 * The module wired by hand, as Spring does it, with the two models replaced by fakes: Spring AI's real in-memory vector store, the real
 * question-answer advisor, the real file reader. Limits are small (3 documents, 5 chunks each) so tests can reach them.
 */
public class Wiring {
    public final FakeEmbeddingModel embeddings = new FakeEmbeddingModel();
    public final ScriptedAssistant assistant = new ScriptedAssistant();
    public final VectorStore vectors = SimpleVectorStore.builder(embeddings).build();
    public final InMemoryChunkStore store = new InMemoryChunkStore(vectors);
    public final RagDefaults defaults = new RagDefaults(500, 50, 4, 0.25, 3, 5, 500);
    public final IngestionService ingestion = new IngestionService(store, new TikaTextExtractor(), new Splitter(), defaults);
    public final Retriever retriever = new Retriever(store);
    public final RagService rag = new RagService(retriever, new PromptAssembler(), assistant, new CitationChecker(), new QuestionAnswerAugmenter(vectors), store, defaults);

    public static final String REFUND = "Refund policy. You can return an item within 45 days for a full refund.";
    public static final String SHIPPING = "Shipping takes 3 to 5 business days. Every order gets a tracking code.";
    public static final String PASSWORD = "To reset your password choose forgot password on the sign-in page.";

    /** Three one-chunk documents. */
    public Wiring withShop() {
        ingestion.ingestText("refunds", REFUND, null, null);
        ingestion.ingestText("shipping", SHIPPING, null, null);
        ingestion.ingestText("account", PASSWORD, null, null);
        return this;
    }
}
