package com.aiengineering.rag_advanced.infrastructure.springai;

import com.aiengineering.rag_advanced.domain.model.Augmented;
import com.aiengineering.rag_advanced.domain.model.Scored;
import com.aiengineering.rag_advanced.domain.port.FrameworkRag;
import com.aiengineering.rag_advanced.infrastructure.vectorstore.ChunkDocuments;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.rag.preretrieval.query.expansion.MultiQueryExpander;
import org.springframework.ai.rag.preretrieval.query.transformation.CompressionQueryTransformer;
import org.springframework.ai.rag.retrieval.search.VectorStoreDocumentRetriever;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.ai.rag.Query;
import java.util.List;

/**
 * <b>Adapter</b>: a similar pipeline assembled from Spring AI's parts (the {@code spring-ai-rag} module).
 * <ul>
 *   <li><b>{@link RetrievalAugmentationAdvisor}</b> is a frame with slots, in this module's order: query transformers (rewrite),
 *       a query expander (other wordings), a document retriever (the search), a joiner (merge), post-processors, and an augmenter
 *       (the prompt). Each slot has a ready-made part and takes your own.</li>
 *   <li><b>What is plugged in here</b>: {@link CompressionQueryTransformer} (history plus follow-up become one standalone
 *       question), {@link MultiQueryExpander}, and {@link VectorStoreDocumentRetriever} with the tenant as a filter expression.</li>
 *   <li><b>What it does not have out of the box</b>: keyword or hybrid search, rank fusion (its joiner concatenates and removes
 *       repeats), and a reranker. Those slots exist; you would write the parts, as this module did by hand.</li>
 *   <li><b>How it is used here</b>: normally the advisor is given to a {@code ChatClient}, which calls its {@code before} step and
 *       then the model. This class calls {@code before} itself and returns the prompt it built, so the prompt can be shown and the
 *       answer call goes through {@code 00-llm-engines}. The two helper parts call the model through Spring AI's own
 *       {@code ChatClient}, so those calls do not follow the engine switch.</li>
 *   <li><b>Two repairs around its parts</b>: the expander's wordings are made distinct, because the advisor fails on two equal
 *       queries, and a post-processor keeps the best {@code topK} documents, because the retriever's {@code topK} counts per wording.</li>
 *   <li><b>Differences you will see</b>: for parent-child chunks its prompt holds the small piece, not the whole section, and every
 *       history line is sent as a user message.</li>
 *   <li><b>Its work runs on the calling thread</b> ({@link SyncTaskExecutor}): the advisor would otherwise start a thread pool of
 *       its own for every advisor built, and the journal could not follow the calls.</li>
 * </ul>
 */
@Component
public class ModularRagAugmenter implements FrameworkRag {
    private final VectorStore vectors;
    private final ObjectProvider<ChatClient.Builder> chatClients;

    public ModularRagAugmenter(VectorStore vectors, ObjectProvider<ChatClient.Builder> chatClients) {
        this.vectors = vectors;
        this.chatClients = chatClients;
    }

    @Override
    public Augmented augment(String tenant, String question, List<String> history, boolean rewrite, int expand, int topK, double threshold) {
        if (!ChunkDocuments.plainName(tenant)) throw new IllegalArgumentException("tenant must be a plain name.");
        RetrievalAugmentationAdvisor.Builder advisor = RetrievalAugmentationAdvisor.builder().taskExecutor(new SyncTaskExecutor())
                .documentRetriever(VectorStoreDocumentRetriever.builder().vectorStore(vectors).topK(topK).similarityThreshold(threshold)
                        .filterExpression(new FilterExpressionBuilder().eq(ChunkDocuments.TENANT, tenant).build()).build());
        if (rewrite && !history.isEmpty()) advisor.queryTransformers(CompressionQueryTransformer.builder().chatClientBuilder(chatClients.getObject()).build());
        advisor.documentPostProcessors((query, documents) -> documents.stream().limit(topK).toList());
        if (expand > 0) {
            MultiQueryExpander wordings = MultiQueryExpander.builder().chatClientBuilder(chatClients.getObject()).numberOfQueries(expand).includeOriginal(true).build();
            advisor.queryExpander(query -> distinct(wordings.expand(query)));
        }

        // The conversation travels as earlier messages of the prompt; the advisor hands them to the transformer as the query's history.
        List<Message> messages = new ArrayList<>();
        for (String line : history) messages.add(new UserMessage(line));
        messages.add(new UserMessage(question));
        ChatClientRequest augmented = advisor.build().before(new ChatClientRequest(new Prompt(messages), new HashMap<>()), null);   // the chain is only needed to go on to the model
        List<Scored> retrieved = documents(augmented.context().get(RetrievalAugmentationAdvisor.DOCUMENT_CONTEXT)).stream().map(ChunkDocuments::toScored).toList();
        return new Augmented(augmented.prompt().getUserMessage().getText(), retrieved);
    }

    /** A model may return the question itself, or the same wording twice. */
    public static List<Query> distinct(List<Query> queries) {
        Set<String> seen = new HashSet<>();
        return queries.stream().filter(q -> seen.add(q.text().strip().toLowerCase(Locale.ROOT))).toList();
    }

    private static List<Document> documents(Object fromContext) {
        if (!(fromContext instanceof List<?> list)) return List.of();
        return list.stream().filter(Document.class::isInstance).map(Document.class::cast).toList();
    }
}
