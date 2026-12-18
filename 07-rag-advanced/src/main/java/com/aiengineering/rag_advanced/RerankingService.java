package com.aiengineering.rag_advanced;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Post-retrieval: reorder candidates by true relevance.
 *
 * <ul>
 *   <li><b>What</b>: take many vector hits, score them more precisely, keep the best few.</li>
 *   <li><b>Why</b>: vector similarity is fast but approximate; a reranker is slower but sharper.</li>
 *   <li><b>When</b>: when the right chunk is retrieved but ranked too low.</li>
 *   <li><b>Where</b>: between retriever and prompt builder.</li>
 *   <li><b>Who</b>: AI engineer; watch added latency and cost.</li>
 *   <li><b>Which</b>: LLM-as-reranker here (simple, one call for all candidates). A cross-encoder reranker API is faster/cheaper at scale.</li>
 *   <li><b>How</b>: one prompt listing numbered candidates -> JSON array of 0-10 scores -> sort.</li>
 * </ul>
 */
@Service
public class RerankingService {
    private static final Logger log = LoggerFactory.getLogger(RerankingService.class);


    public record Ranked(String text, int score) {}

    private final ChatClient chatClient;

    public RerankingService(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    public List<Ranked> rerank(String question, List<Document> candidates, int topN) {
        if (candidates.isEmpty()) return List.of();
        log.debug("rerank: asking the LLM to score {} candidate(s) in ONE call, keeping top {}", candidates.size(), topN);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < candidates.size(); i++) sb.append(i + 1).append(". ").append(candidates.get(i).getText()).append("\n");
        List<Integer> scores = chatClient.prompt().user("""
                Score each numbered passage 0-10 for how well it answers the question. Return a JSON array of %d integers, in order.
                Question: %s
                Passages:
                %s
                """.formatted(candidates.size(), question, sb)).call().entity(new ParameterizedTypeReference<List<Integer>>() {});
        log.debug("rerank: scores returned by the model = {}", scores);
        List<Ranked> out = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) out.add(new Ranked(candidates.get(i).getText(), i < scores.size() ? scores.get(i) : 0));
        out.sort(Comparator.comparingInt(Ranked::score).reversed());
        return out.subList(0, Math.min(topN, out.size()));
    }
}
