package com.aiengineering.rag_advanced;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Retrieval that respects who is asking.
 *
 * <ul>
 *   <li><b>What</b>: stores each chunk with a tenant tag and filters EVERY search by tenant.</li>
 *   <li><b>Why</b>: without it, RAG leaks confidential documents to unauthorized users - a top enterprise risk.</li>
 *   <li><b>When</b>: always, in multi-user or multi-tenant systems.</li>
 *   <li><b>Where</b>: the filter runs inside the DB query (never "filter after retrieval").</li>
 *   <li><b>Who</b>: the tenant must come from the authenticated principal. This demo takes it as a parameter ONLY so you can play.</li>
 *   <li><b>Which</b>: the tenant id is validated against a strict pattern because it is spliced into a filter expression (injection risk).</li>
 *   <li><b>How</b>: {@code SearchRequest.builder().filterExpression("tenant == 'acme'")}.</li>
 * </ul>
 */
@Component
public class AccessControlledRetriever {
    private static final Logger log = LoggerFactory.getLogger(AccessControlledRetriever.class);


    private static final Pattern SAFE_TENANT = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    private final VectorStore vectorStore;
    private final ChunkingPolicy chunking;

    public AccessControlledRetriever(VectorStore vectorStore, ChunkingPolicy chunking) {
        this.vectorStore = vectorStore;
        this.chunking = chunking;
    }

    public int add(String tenantId, String source, String text) {
        checkTenant(tenantId);
        List<Document> docs = new ArrayList<>();
        int n = 0;
        for (String chunk : chunking.split(text)) {
            String id = UUID.nameUUIDFromBytes((tenantId + "/" + source + "#" + (++n)).getBytes(StandardCharsets.UTF_8)).toString();
            docs.add(new Document(id, chunk, Map.of("tenant", tenantId, "source", source)));
        }
        vectorStore.add(docs);
        return docs.size();
    }

    public List<Document> retrieve(String question, String tenantId, int topK) {
        checkTenant(tenantId);
        log.debug("tenant-filtered search: filter=\"tenant == '{}'\" is applied INSIDE the vector query, topK={}", tenantId, topK);
        return vectorStore.similaritySearch(SearchRequest.builder().query(question).topK(topK)
                .filterExpression("tenant == '" + tenantId + "'").build());
    }

    private static void checkTenant(String tenantId) {
        if (tenantId == null || !SAFE_TENANT.matcher(tenantId).matches()) throw new IllegalArgumentException("invalid tenant id");
    }
}
