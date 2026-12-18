package com.aiengineering.rag_advanced;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Pre-retrieval: improve the question before searching.
 *
 * <ul>
 *   <li><b>What</b>: rewrite vague questions and expand them into several search queries (multi-query).</li>
 *   <li><b>Why</b>: users type short, ambiguous questions; embeddings of vague text retrieve vague chunks.</li>
 *   <li><b>When</b>: multi-turn chats and noisy user input.</li>
 *   <li><b>Where</b>: first stage of the RAG pipeline.</li>
 *   <li><b>Who</b>: costs an extra LLM call - decide with product/finance.</li>
 *   <li><b>Which</b>: hand-written here to show the idea; Spring AI also ships RewriteQueryTransformer, MultiQueryExpander and CompressionQueryTransformer (spring-ai-rag).</li>
 *   <li><b>How</b>: ask the model for N alternative phrasings as a JSON list; retrieve for each and merge.</li>
 * </ul>
 */
@Component
public class QueryTransformPipeline {
    private static final Logger log = LoggerFactory.getLogger(QueryTransformPipeline.class);


    private final ChatClient chatClient;

    public QueryTransformPipeline(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    public List<String> transform(String userQuestion, List<String> chatHistory) {
        log.debug("query expansion: rewriting \"{}\" using {} history line(s)", userQuestion, chatHistory == null ? 0 : chatHistory.size());
        String history = chatHistory == null || chatHistory.isEmpty() ? "(none)" : String.join("\n", chatHistory);
        return chatClient.prompt().user("""
                Rewrite the question into 3 different standalone search queries that could find the answer in a
                document store. Resolve pronouns using the history. Return a JSON array of 3 strings only.
                History:
                %s
                Question: %s
                """.formatted(history, userQuestion)).call().entity(new ParameterizedTypeReference<List<String>>() {});
    }
}
