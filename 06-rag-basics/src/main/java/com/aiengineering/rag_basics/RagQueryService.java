package com.aiengineering.rag_basics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Online pipeline: question -> relevant chunks -> grounded answer.
 *
 * <ul>
 *   <li><b>What</b>: retrieves top-k chunks and asks the LLM to answer ONLY from them.</li>
 *   <li><b>Why</b>: reduces hallucination and lets you show citations.</li>
 *   <li><b>When</b>: every user question on your knowledge base.</li>
 *   <li><b>Where</b>: service layer called by {@link RagController}.</li>
 *   <li><b>Who</b>: in multi-user systems apply per-user filters (module 07).</li>
 *   <li><b>Which</b>: we build the prompt by hand so you SEE the mechanics; the capstone uses QuestionAnswerAdvisor for the same job.</li>
 *   <li><b>How</b>: similaritySearch -> context block -> ChatClient. No relevant chunk => "I don't know" without calling the LLM (saves money, avoids guessing).</li>
 * </ul>
 */
@Service
public class RagQueryService {
    private static final Logger log = LoggerFactory.getLogger(RagQueryService.class);


    public record Answer(String answer, List<String> sources, List<String> chunks, List<Double> scores) {}

    private static final String SYSTEM = """
            Answer the question using ONLY the context below. If the context does not contain the answer,
            reply exactly: I don't know based on the available documents.
            Context:
            %s
            """;

    private final ChatClient chatClient;
    private final VectorStore vectorStore;

    public RagQueryService(ChatClient.Builder builder, VectorStore vectorStore) {
        this.chatClient = builder.build();
        this.vectorStore = vectorStore;
    }

    /** Retrieval only - useful to debug "why did it answer that?". */
    public static final double DEFAULT_THRESHOLD = 0.2;

    public List<Document> search(String question, int topK) {
        return search(question, topK, DEFAULT_THRESHOLD);
    }

    /** threshold = minimum similarity (0 to 1). Lower finds more but noisier chunks; higher is stricter. */
    public List<Document> search(String question, int topK, double threshold) {
        return vectorStore.similaritySearch(SearchRequest.builder().query(question).topK(topK).similarityThreshold(threshold).build());
    }

    private static String abbreviate(String s) { return s.length() > 90 ? s.substring(0, 90) + "..." : s; }

    public Answer answer(String question) { return answer(question, 4, DEFAULT_THRESHOLD); }

    public Answer answer(String question, int k, double threshold) {
        List<Document> hits = search(question, k, threshold);
        log.debug("RAG step 1/3 retrieve: {} chunk(s) above similarity threshold {} (topK={}) for question \"{}\"", hits.size(), threshold, k, question);
        hits.forEach(h -> log.debug("  chunk score={} source={} text=\"{}\"", h.getScore(), h.getMetadata().get("source"), abbreviate(h.getText())));
        if (hits.isEmpty()) {
            log.debug("RAG step 2/3 skipped: nothing relevant, answering \"I don't know\" WITHOUT calling the LLM (saves cost, avoids guessing)");
            return new Answer("I don't know based on the available documents.", List.of(), List.of(), List.of());
        }
        log.debug("RAG step 2/3 build prompt: {} chunk(s) placed in the system prompt as context", hits.size());
        String context = hits.stream().map(Document::getText).collect(Collectors.joining("\n---\n"));
        log.debug("RAG step 3/3 call LLM with context + question");
        String answer = chatClient.prompt().system(SYSTEM.formatted(context)).user(question).call().content();
        List<String> sources = hits.stream().map(d -> String.valueOf(d.getMetadata().get("source"))).distinct().toList();
        return new Answer(answer, sources, hits.stream().map(Document::getText).toList(),
                hits.stream().map(d -> d.getScore() == null ? 0.0 : d.getScore()).toList());
    }
}
