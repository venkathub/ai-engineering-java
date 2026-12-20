package com.aiengineering.embeddings.infrastructure.springai;

import com.aiengineering.embeddings.domain.model.EmbedOptions;
import com.aiengineering.embeddings.domain.model.Embedded;
import com.aiengineering.embeddings.domain.port.Embedder;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

/**
 * The embedding call, through Spring AI's {@link EmbeddingModel}.
 * <ul>
 *   <li><b>One request, many texts</b>: {@link EmbeddingRequest} takes a list. The response holds one {@link Embedding} per text, each with
 *       the index of the text it belongs to, so they are put back in order by that index and not by trust.</li>
 *   <li><b>Options per request</b>: the model name and, for {@code text-embedding-3-*}, a shorter {@code dimensions}. Spring AI's generic
 *       {@link EmbeddingOptions} carries both, so this class needs no OpenAI type; the provider is chosen in {@code application.yml}.</li>
 *   <li><b>Usage</b>: an embedding call reports input tokens only. There is no output text to count.</li>
 *   <li><b>Failures</b> (bad key, rate limit, unknown model) are thrown as they come; the shared error handler turns them into a masked 502.</li>
 * </ul>
 */
@Component
public class SpringAiEmbedder implements Embedder {
    private final EmbeddingModel model;

    public SpringAiEmbedder(EmbeddingModel model) {
        this.model = model;
    }

    @Override
    public Embedded embed(List<String> texts, EmbedOptions options) {
        EmbeddingOptions.Builder request = EmbeddingOptions.builder().model(options.model());
        if (options.dimensions() != null) request.dimensions(options.dimensions());
        EmbeddingResponse response = model.call(new EmbeddingRequest(texts, request.build()));

        List<float[]> vectors = response.getResults().stream()
                .sorted(Comparator.comparingInt(e -> e.getIndex() == null ? 0 : e.getIndex()))
                .map(Embedding::getOutput).toList();
        if (vectors.size() != texts.size()) {
            throw new IllegalStateException("The embedding model returned " + vectors.size() + " vectors for " + texts.size() + " texts.");
        }
        var usage = response.getMetadata() == null ? null : response.getMetadata().getUsage();
        int tokens = usage == null || usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
        return new Embedded(vectors, options.model(), vectors.get(0).length, tokens, 1, 0);
    }
}
