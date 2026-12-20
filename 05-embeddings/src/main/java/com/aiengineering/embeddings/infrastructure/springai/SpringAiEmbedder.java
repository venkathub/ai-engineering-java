package com.aiengineering.embeddings.infrastructure.springai;

import com.aiengineering.embeddings.domain.model.EmbedOptions;
import com.aiengineering.embeddings.domain.model.Embedded;
import com.aiengineering.embeddings.domain.port.Embedder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The embedding call, through Spring AI's {@link EmbeddingModel}.
 * <ul>
 *   <li><b>One request, many texts</b>: {@link EmbeddingRequest} takes a list. The response holds one {@link Embedding} per text, each with
 *       the index of the text it belongs to. Each vector is placed by that index, and an answer that does not hold exactly one vector per
 *       text is refused.</li>
 *   <li><b>Options per request</b>: the model name and, for {@code text-embedding-3-*}, a shorter {@code dimensions}. Spring AI's generic
 *       {@link EmbeddingOptions} carries both, so this class needs no OpenAI type; the provider is chosen in {@code application.yml}.</li>
 *   <li><b>Usage</b>: an embedding call reports input tokens only. There is no output text to count. When the provider sends no usage,
 *       the count is 0 and a warning is logged; whether the size of the vectors is the one asked for is checked by {@code CachedEmbedder}.</li>
 *   <li><b>Failures</b> (bad key, rate limit, unknown model) are thrown as they come; the shared error handler turns them into a masked 502.</li>
 * </ul>
 */
@Component
public class SpringAiEmbedder implements Embedder {
    private static final Logger log = LoggerFactory.getLogger(SpringAiEmbedder.class);

    private final EmbeddingModel model;

    public SpringAiEmbedder(EmbeddingModel model) {
        this.model = model;
    }

    @Override
    public Embedded embed(List<String> texts, EmbedOptions options) {
        EmbeddingOptions.Builder request = EmbeddingOptions.builder().model(options.model());
        if (options.dimensions() != null) request.dimensions(options.dimensions());
        EmbeddingResponse response = model.call(new EmbeddingRequest(texts, request.build()));

        if (response == null || response.getResults() == null) throw new IllegalStateException("The embedding model returned no result.");
        float[][] byText = new float[texts.size()][];
        List<Embedding> results = response.getResults();
        if (results.size() != texts.size()) {
            throw new IllegalStateException("The embedding model returned " + results.size() + " vectors for " + texts.size() + " texts.");
        }
        for (int position = 0; position < results.size(); position++) {
            Embedding e = results.get(position);
            int index = e.getIndex() == null ? position : e.getIndex();   // no index given: the provider's order is all there is
            if (index < 0 || index >= byText.length || byText[index] != null || e.getOutput() == null) {
                throw new IllegalStateException("The embedding model's answer does not hold exactly one vector per text (index " + index + ").");
            }
            byText[index] = e.getOutput();
        }
        var usage = response.getMetadata() == null ? null : response.getMetadata().getUsage();
        Integer tokens = usage == null ? null : usage.getPromptTokens();
        if (tokens == null) {
            // The call was still paid for. Reported as 0 tokens to the caller, so leave a trace of the difference for whoever runs this.
            log.warn("The embedding model {} sent no token usage for {} text(s); the answer will say 0 input tokens.", options.model(), texts.size());
        }
        return new Embedded(List.of(byText), options.model(), byText[0].length, tokens == null ? 0 : tokens, 1, 0);
    }
}
