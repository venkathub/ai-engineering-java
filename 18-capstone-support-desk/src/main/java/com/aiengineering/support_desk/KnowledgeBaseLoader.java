package com.aiengineering.support_desk;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Loads knowledge/*.md into the vector store at start-up.
 *
 * <ul>
 *   <li><b>What</b>: read -> chunk -> embed -> store.</li>
 *   <li><b>Why</b>: gives the assistant its company knowledge.</li>
 *   <li><b>When</b>: on start-up when {@code app.ingest-on-startup=true}.</li>
 *   <li><b>Where</b>: files in src/main/resources/knowledge.</li>
 *   <li><b>Who</b>: support team owns the content.</li>
 *   <li><b>Which</b>: idempotent - chunk ids are derived from file name + chunk index, so restarts overwrite instead of duplicating. (Edited files that shrink leave stale chunks: learner TODO.)</li>
 *   <li><b>How</b>: {@link TokenTextSplitter} then {@code vectorStore.add}.</li>
 * </ul>
 */
@Component
public class KnowledgeBaseLoader implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(KnowledgeBaseLoader.class);


    private final VectorStore vectorStore;
    private final boolean enabled;

    public KnowledgeBaseLoader(VectorStore vectorStore, @Value("${app.ingest-on-startup:false}") boolean enabled) {
        this.vectorStore = vectorStore;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!enabled) return;
        List<Document> docs = new ArrayList<>();
        for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath:knowledge/*.md")) {
            String text = new String(r.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            docs.add(new Document(text, Map.of("source", String.valueOf(r.getFilename()))));
        }
        List<Document> chunks = new TokenTextSplitter().apply(docs);
        List<Document> stable = new ArrayList<>();
        java.util.Map<Object, Integer> counters = new java.util.HashMap<>();
        for (Document c : chunks) {
            Object source = c.getMetadata().get("source");
            int n = counters.merge(source, 1, Integer::sum);
            String id = java.util.UUID.nameUUIDFromBytes((source + "#" + n).getBytes(StandardCharsets.UTF_8)).toString();
            stable.add(new Document(id, c.getText(), c.getMetadata()));
        }
        log.debug("knowledge base: storing {} chunk(s) from classpath:knowledge/*.md", stable.size());
        vectorStore.add(stable); // same ids -> upsert
    }
}
