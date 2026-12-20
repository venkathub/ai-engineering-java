package com.aiengineering.rag_basics.application;

import com.aiengineering.rag_basics.domain.model.ChunkPreview;
import com.aiengineering.rag_basics.domain.model.DocumentInfo;
import com.aiengineering.rag_basics.domain.model.Ingested;
import com.aiengineering.rag_basics.domain.model.StoredChunk;
import com.aiengineering.rag_basics.support.Wiring;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IngestionServiceTest {
    private static final String LONG = """
            Refunds are possible within 45 days. The money goes back to the card you paid with.

            Shipping takes three to five business days. Express shipping takes one day and costs twelve euros.

            Passwords are reset from the sign-in page. The link in the email is valid for thirty minutes.""";

    private Wiring w;
    private IngestionService ingestion;

    @BeforeEach
    void wire() {
        w = new Wiring();
        ingestion = w.ingestion;
    }

    @Test
    void previewSplitsWithoutEmbeddingOrStoringAnything() {
        ChunkPreview p = ingestion.preview(LONG, 120, 0);
        assertThat(p.chunks()).hasSize(3);
        assertThat(p.size()).isEqualTo(120);
        assertThat(p.characters()).isEqualTo(LONG.strip().length());
        assertThat(p.estimatedTokens()).isBetween(60, 80);
        assertThat(w.embeddings.calls).as("free").isEmpty();
        assertThat(ingestion.documents()).isEmpty();
        assertThat(ingestion.preview("short", null, null).size()).as("defaults").isEqualTo(500);
    }

    @Test
    void ingestingEmbedsEveryChunkAndStoresItUnderTheSource() {
        Ingested done = ingestion.ingestText("shop", LONG, 120, 0);
        assertThat(done).isEqualTo(new Ingested("shop", LONG.strip().length(), 3, 0, 120, 0));
        assertThat(w.embeddings.textsEmbedded()).as("one vector per chunk").isEqualTo(3);
        assertThat(ingestion.documents()).extracting(DocumentInfo::source, DocumentInfo::chunks).containsExactly(org.assertj.core.groups.Tuple.tuple("shop", 3));
        List<StoredChunk> chunks = ingestion.document("shop").chunks();
        assertThat(chunks).extracting(StoredChunk::index).containsExactly(1, 2, 3);
        assertThat(chunks.get(1).text()).startsWith("Shipping takes");
        assertThat(ingestion.document("shop").characters()).isEqualTo(chunks.stream().mapToInt(c -> c.text().length()).sum());
    }

    @Test
    void ingestingTheSameSourceAgainReplacesItCompletely() {
        ingestion.ingestText("shop", LONG, 120, 0);
        Ingested again = ingestion.ingestText("shop", "Only one sentence is left now.", null, null);
        assertThat(again.chunks()).isEqualTo(1);
        assertThat(again.replacedChunks()).as("the three old chunks are gone").isEqualTo(3);
        assertThat(ingestion.document("shop").chunks()).extracting(StoredChunk::text).containsExactly("Only one sentence is left now.");
        assertThat(w.retriever.retrieve("shipping express", 4, 0.2).used()).as("an old chunk can no longer be retrieved").isZero();
    }

    @Test
    void whenEmbeddingFailsTheOldVersionIsStillComplete() {
        ingestion.ingestText("shop", LONG, 120, 0);
        w.embeddings.failure = new IllegalStateException("rate limited");
        assertThatThrownBy(() -> ingestion.ingestText("shop", "A new version.", null, null)).hasMessage("rate limited");
        w.embeddings.failure = null;
        assertThat(ingestion.document("shop").chunks()).as("nothing was removed").hasSize(3);
        assertThat(w.retriever.retrieve("shipping express", 4, 0.2).used()).isPositive();
    }

    @Test
    void theNumberOfChunksAndOfDocumentsIsLimitedBeforeAnythingIsPaidFor() {
        assertThatThrownBy(() -> ingestion.ingestText("big", ("word ".repeat(30) + "\n\n").repeat(8), 150, 0)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("limited to 5");
        assertThat(w.embeddings.calls).isEmpty();
        w.withShop();
        int paid = w.embeddings.textsEmbedded();
        assertThatThrownBy(() -> ingestion.ingestText("fourth", "One more.", null, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("3 documents");
        assertThat(w.embeddings.textsEmbedded()).isEqualTo(paid);
        assertThat(ingestion.ingestText("refunds", "A new refund text.", null, null).replacedChunks()).as("replacing an existing document is still allowed at the limit").isEqualTo(1);
    }

    @Test
    void badInputIsRefusedBeforeAnyModelCall() {
        assertThatThrownBy(() -> ingestion.ingestText("notes.js", "text", null, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Source name");
        assertThatThrownBy(() -> ingestion.ingestText("ok", "  ", null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ingestion.ingestText("ok", "text", 50, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ingestion.document("a/b")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ingestion.delete("a.b")).isInstanceOf(IllegalArgumentException.class);
        assertThat(w.embeddings.calls).isEmpty();
    }

    @Test
    void aTextFileIsReadAndNamedAfterTheFile() {
        Ingested done = ingestion.ingestFile("Refund Policy.txt", Wiring.REFUND.getBytes(StandardCharsets.UTF_8), null, null);
        assertThat(done.source()).isEqualTo("Refund-Policy");
        assertThat(ingestion.document("Refund-Policy").chunks().get(0).text()).contains("within 45 days");
    }

    @Test
    void aFileOfAnotherTypeOrWithoutContentIsRefusedBeforeItIsParsed() {
        assertThatThrownBy(() -> ingestion.ingestFile("run.exe", new byte[]{1, 2, 3}, null, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("File type");
        assertThatThrownBy(() -> ingestion.ingestFile("empty.txt", new byte[0], null, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("empty");
        assertThatThrownBy(() -> ingestion.ingestFile("blank.txt", "   \n ".getBytes(StandardCharsets.UTF_8), null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(w.embeddings.calls).isEmpty();
    }

    @Test
    void theSampleDocumentsAreIngestedWithTheDefaultChunking() {
        List<Ingested> done = ingestion.ingestSample();
        assertThat(done).extracting(Ingested::source).containsExactly("refund-policy", "shipping", "account-help");
        assertThat(done).allSatisfy(d -> assertThat(d.chunks()).isBetween(1, 5));
        assertThat(ingestion.ingestSample()).as("doing it again replaces, it does not duplicate").allSatisfy(d -> assertThat(d.replacedChunks()).isEqualTo(d.chunks()));
        assertThat(ingestion.documents()).hasSize(3);
    }

    @Test
    void deletingRemovesTheChunksAndDeletingAgainIsNotAnError() {
        w.withShop();
        assertThat(ingestion.delete("shipping").removedChunks()).isEqualTo(1);
        assertThat(ingestion.delete("shipping").removedChunks()).isZero();
        assertThat(ingestion.documents()).extracting(DocumentInfo::source).containsExactly("account", "refunds");
        assertThat(ingestion.document("shipping").chunks()).as("an unknown source is an empty document").isEmpty();
        assertThat(w.retriever.retrieve("tracking code order", 4, 0.01).hits()).noneMatch(h -> h.source().equals("shipping"));
    }
}
