package com.aiengineering.rag_advanced.support;

import com.aiengineering.rag_advanced.application.CitationChecker;
import com.aiengineering.rag_advanced.application.Fuser;
import com.aiengineering.rag_advanced.application.IngestionService;
import com.aiengineering.rag_advanced.application.PromptAssembler;
import com.aiengineering.rag_advanced.application.QueryExpander;
import com.aiengineering.rag_advanced.application.QueryRewriter;
import com.aiengineering.rag_advanced.application.RagDefaults;
import com.aiengineering.rag_advanced.application.RagService;
import com.aiengineering.rag_advanced.application.Reranker;
import com.aiengineering.rag_advanced.application.Retriever;
import com.aiengineering.rag_advanced.application.SampleCorpus;
import com.aiengineering.rag_advanced.application.ScoreboardService;
import com.aiengineering.rag_advanced.application.Splitter;
import com.aiengineering.rag_advanced.domain.model.Augmented;
import com.aiengineering.rag_advanced.domain.model.SearchMode;
import com.aiengineering.rag_advanced.domain.model.SearchOptions;
import com.aiengineering.rag_advanced.domain.port.ChunkStore;
import com.aiengineering.rag_advanced.domain.port.FrameworkRag;

import java.util.ArrayList;
import java.util.List;

/**
 * The module wired by hand, as Spring does it, with the two models replaced by fakes and the database by {@link FakeChunkStore}.
 * Limits are small (4 documents per tenant beyond the sample would not fit: 8 documents, 12 chunks each) so tests can reach them.
 */
public class Wiring {
    /** Fits the fake embeddings: one shared word scores above it, no shared word below. */
    public static final double THRESHOLD = 0.1;
    public final FakeEmbeddingModel embeddings = new FakeEmbeddingModel();
    public final ScriptedAssistant assistant = new ScriptedAssistant();
    public final ChunkStore store;
    public final RagDefaults defaults = new RagDefaults(500, 50, 200, 3, 8, THRESHOLD, 2, 3, 8, 12);
    public final IngestionService ingestion;
    public final Retriever retriever;
    public final RagService rag;
    public final ScoreboardService scoreboard;
    /** What the framework port was asked, and what it will answer. */
    public final List<String> frameworkCalls = new ArrayList<>();
    public Augmented frameworkResult = new Augmented("Context information is below.", List.of());

    public Wiring() {
        this(null);
    }

    public Wiring(ChunkStore real) {
        store = real == null ? new FakeChunkStore(embeddings) : real;
        ingestion = new IngestionService(store, new Splitter(), defaults);
        retriever = new Retriever(store, new QueryRewriter(assistant), new QueryExpander(assistant), new Fuser(), new Reranker(assistant), defaults);
        FrameworkRag framework = (tenant, question, history, rewrite, expand, topK, threshold) -> {
            frameworkCalls.add(tenant + "|" + question + "|" + history.size() + "|" + rewrite + "|" + expand + "|" + topK + "|" + threshold);
            return frameworkResult;
        };
        rag = new RagService(retriever, new QueryRewriter(assistant), new QueryExpander(assistant), new PromptAssembler(), assistant, new CitationChecker(), framework,
                store, defaults);
        scoreboard = new ScoreboardService(retriever, store, defaults);
    }

    /** The sample documents of both tenants. */
    public Wiring withSample() {
        ingestion.ingestSample();
        return this;
    }

    public static SearchOptions northwind(String question) {
        return new SearchOptions(SampleCorpus.NORTHWIND, null, question, List.of(), SearchMode.VECTOR, false, 0, false, 3, THRESHOLD);
    }

    public static SearchOptions with(SearchOptions o, SearchMode mode, boolean rewrite, int expand, boolean rerank) {
        return new SearchOptions(o.tenant(), o.source(), o.question(), o.history(), mode, rewrite, expand, rerank, o.topK(), o.threshold());
    }

    public static SearchOptions history(SearchOptions o, String... lines) {
        return new SearchOptions(o.tenant(), o.source(), o.question(), List.of(lines), o.mode(), o.rewrite(), o.expand(), o.rerank(), o.topK(), o.threshold());
    }
}
