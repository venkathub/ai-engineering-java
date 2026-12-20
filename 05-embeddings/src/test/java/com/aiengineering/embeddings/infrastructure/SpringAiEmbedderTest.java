package com.aiengineering.embeddings.infrastructure;

import com.aiengineering.embeddings.domain.model.EmbedOptions;
import com.aiengineering.embeddings.infrastructure.springai.SpringAiEmbedder;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.embedding.EmbeddingResponseMetadata;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The adapter against a hand-made Spring AI {@link EmbeddingModel}: what it asks for and how it reads the answer. No network. */
class SpringAiEmbedderTest {
    /** Answers each text with a one-number vector holding the text's length, in REVERSE order, the way a provider is allowed to. */
    static class StubModel implements EmbeddingModel {
        final List<EmbeddingRequest> requests = new ArrayList<>();
        boolean dropOne;
        boolean noUsage;
        boolean sameIndexTwice;
        boolean noIndexes;

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            requests.add(request);
            List<Embedding> results = new ArrayList<>();
            List<String> texts = request.getInstructions();
            if (noIndexes) {
                for (String text : texts) results.add(new Embedding(new float[]{text.length()}, null));
            } else {
                for (int i = texts.size() - 1; i >= (dropOne ? 1 : 0); i--) results.add(new Embedding(new float[]{texts.get(i).length()}, sameIndexTwice ? 0 : i));
            }
            return new EmbeddingResponse(results, noUsage ? new EmbeddingResponseMetadata() : new EmbeddingResponseMetadata("stub", new DefaultUsage(11, 0)));
        }

        @Override
        public float[] embed(Document document) {
            throw new UnsupportedOperationException("not used by the adapter");
        }
    }

    @Test
    void oneRequestCarriesAllTextsWithTheModelAndSize() {
        var stub = new StubModel();
        new SpringAiEmbedder(stub).embed(List.of("a", "bb", "ccc"), new EmbedOptions("text-embedding-3-small", 256));
        assertThat(stub.requests).hasSize(1);
        assertThat(stub.requests.get(0).getInstructions()).containsExactly("a", "bb", "ccc");
        assertThat(stub.requests.get(0).getOptions().getModel()).isEqualTo("text-embedding-3-small");
        assertThat(stub.requests.get(0).getOptions().getDimensions()).isEqualTo(256);
    }

    @Test
    void withoutASizeNoneIsSentSoTheModelUsesItsOwn() {
        var stub = new StubModel();
        new SpringAiEmbedder(stub).embed(List.of("a"), new EmbedOptions("text-embedding-3-large", null));
        assertThat(stub.requests.get(0).getOptions().getDimensions()).isNull();
        assertThat(stub.requests.get(0).getOptions().getModel()).isEqualTo("text-embedding-3-large");
    }

    @Test
    void vectorsArePutBackInTheOrderOfTheTextsByTheirIndex() {
        var e = new SpringAiEmbedder(new StubModel()).embed(List.of("a", "bb", "ccc"), new EmbedOptions("m", null));
        assertThat(e.vectors()).hasSize(3);
        assertThat(e.vectors().get(0)).containsExactly(1f);
        assertThat(e.vectors().get(1)).containsExactly(2f);
        assertThat(e.vectors().get(2)).containsExactly(3f);
        assertThat(e.model()).isEqualTo("m");
        assertThat(e.dimensions()).isEqualTo(1);
        assertThat(e.inputTokens()).isEqualTo(11);
        assertThat(e.providerCalls()).isEqualTo(1);
        assertThat(e.cacheHits()).isZero();
    }

    @Test
    void missingUsageCountsAsZeroTokensAndAMissingVectorIsAnError() {
        var quiet = new StubModel();
        quiet.noUsage = true;
        assertThat(new SpringAiEmbedder(quiet).embed(List.of("a"), new EmbedOptions("m", null)).inputTokens()).isZero();
        var broken = new StubModel();
        broken.dropOne = true;
        assertThatThrownBy(() -> new SpringAiEmbedder(broken).embed(List.of("a", "bb"), new EmbedOptions("m", null)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("1 vectors for 2 texts");
    }

    @Test
    void anAnswerThatDoesNotHoldOneVectorPerTextIsRefused() {
        var twice = new StubModel();
        twice.sameIndexTwice = true;
        assertThatThrownBy(() -> new SpringAiEmbedder(twice).embed(List.of("a", "bb"), new EmbedOptions("m", null)))
                .as("two vectors both claiming to belong to the first text").isInstanceOf(IllegalStateException.class).hasMessageContaining("one vector per text");
    }

    @Test
    void withoutIndexesTheProvidersOrderIsUsed() {
        var plain = new StubModel();
        plain.noIndexes = true;
        var e = new SpringAiEmbedder(plain).embed(List.of("a", "bb", "ccc"), new EmbedOptions("m", null));
        assertThat(e.vectors().get(0)).containsExactly(1f);
        assertThat(e.vectors().get(2)).containsExactly(3f);
    }
}
