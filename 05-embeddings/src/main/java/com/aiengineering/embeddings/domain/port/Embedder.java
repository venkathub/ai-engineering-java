package com.aiengineering.embeddings.domain.port;

import com.aiengineering.embeddings.domain.model.EmbedOptions;
import com.aiengineering.embeddings.domain.model.Embedded;

import java.util.List;

/**
 * <b>Port</b>: turns texts into vectors. One call may carry many texts; the vectors come back in the same order.
 * The adapter is Spring AI's {@code EmbeddingModel} (OpenAI here; Anthropic offers no embeddings API). Tests use a fake that needs no key.
 */
public interface Embedder {
    Embedded embed(List<String> texts, EmbedOptions options);
}
