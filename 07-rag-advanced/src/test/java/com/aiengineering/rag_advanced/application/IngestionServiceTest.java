package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.ChunkPreview;
import com.aiengineering.rag_advanced.domain.model.DocumentInfo;
import com.aiengineering.rag_advanced.domain.model.Ingested;
import com.aiengineering.rag_advanced.domain.model.StoredChunk;
import com.aiengineering.rag_advanced.support.Wiring;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IngestionServiceTest {
    private static final String TENT = """
            ## Trailhead 2 tent
            A two-person, three-season tent that weighs 1.9 kg. The warranty is 5 years and covers poles, seams and zips. Sand and salt damage are not covered.

            ## Emberlite stove
            A gas stove that boils one litre in 3 minutes. The warranty is 2 years and covers the burner and the valve.
            """;
    private final Wiring w = new Wiring();

    @Test
    void aPreviewSplitsWithoutEmbeddingOrStoringAnything() {
        ChunkPreview headings = w.ingestion.preview(TENT, null, null, null, null);
        assertThat(headings.strategy()).as("headings is the default").isEqualTo("headings");
        assertThat(headings.chunkSize()).isEqualTo(500);
        assertThat(headings.pieces()).hasSize(2);
        assertThat(headings.distinctContexts()).isEqualTo(2);
        assertThat(headings.characters()).isEqualTo(TENT.strip().length());
        ChunkPreview children = w.ingestion.preview(TENT, "parent-child", 500, 0, 100);
        assertThat(children.childSize()).isEqualTo(100);
        assertThat(children.pieces().size()).as("more, smaller pieces to search").isGreaterThan(2);
        assertThat(children.distinctContexts()).as("the same two sections for the prompt").isEqualTo(2);
        assertThat(children.searchedTokens()).isGreaterThan(headings.searchedTokens() - 10);
        assertThat(w.ingestion.preview(TENT, "fixed", null, null, null).pieces()).hasSize(1);
        assertThat(w.embeddings.calls).isEmpty();
        assertThat(w.store.documents("acme")).isEmpty();
        assertThatThrownBy(() -> w.ingestion.preview(TENT, "semantic", null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.ingestion.preview(" ", null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aTextIsStoredUnderItsTenantWithOneEmbeddingCall() {
        Ingested done = w.ingestion.ingestText("acme", "products", TENT, "parent-child", 500, 0, 100);
        assertThat(done.tenant()).isEqualTo("acme");
        assertThat(done.strategy()).isEqualTo("parent-child");
        assertThat(done.replacedChunks()).isZero();
        assertThat(w.embeddings.calls).hasSize(1);
        List<StoredChunk> chunks = w.store.chunks("acme", "products");
        assertThat(chunks).hasSize(done.chunks());
        assertThat(chunks).allSatisfy(c -> {
            assertThat(c.tenant()).isEqualTo("acme");
            assertThat(c.context().length()).isGreaterThanOrEqualTo(c.text().length());
        });
        assertThat(w.embeddings.calls.get(0)).as("the small pieces are embedded, not their sections").containsExactlyElementsOf(chunks.stream().map(StoredChunk::text).toList());
        assertThat(w.ingestion.document("acme", "products").chunks()).isEqualTo(chunks);
        assertThat(w.ingestion.document("globex", "products").chunks()).as("another tenant sees an empty document, not an error").isEmpty();
    }

    @Test
    void ingestingASourceAgainReplacesItForThatTenantOnly() {
        w.ingestion.ingestText("acme", "notes", "Opening hours are 9 to 5.", null, null, null, null);
        w.ingestion.ingestText("globex", "notes", "We are closed on Mondays.", null, null, null, null);
        Ingested again = w.ingestion.ingestText("acme", "notes", "Opening hours are 10 to 6.", null, null, null, null);
        assertThat(again.replacedChunks()).isEqualTo(1);
        assertThat(w.store.chunks("acme", "notes")).extracting(StoredChunk::text).containsExactly("Opening hours are 10 to 6.");
        assertThat(w.store.chunks("globex", "notes")).extracting(StoredChunk::text).containsExactly("We are closed on Mondays.");
    }

    @Test
    void whenEmbeddingFailsTheOldVersionStays() {
        w.ingestion.ingestText("acme", "notes", "Opening hours are 9 to 5.", null, null, null, null);
        w.embeddings.failure = new IllegalStateException("rate limited");
        assertThatThrownBy(() -> w.ingestion.ingestText("acme", "notes", "Opening hours are 10 to 6.", null, null, null, null)).hasMessageContaining("rate limited");
        assertThat(w.store.chunks("acme", "notes")).extracting(StoredChunk::text).containsExactly("Opening hours are 9 to 5.");
    }

    @Test
    void whenRemovingTheOldVersionFailsTheNewOneIsTakenOutAgain() {
        w.ingestion.ingestText("acme", "notes", "Opening hours are 9 to 5.", null, null, null, null);
        ((com.aiengineering.rag_advanced.support.FakeChunkStore) w.store).failNextRemove = new IllegalStateException("database blip");
        assertThatThrownBy(() -> w.ingestion.ingestText("acme", "notes", "Opening hours are 10 to 6.", null, null, null, null)).hasMessageContaining("database blip");
        assertThat(w.store.chunks("acme", "notes")).as("one version, not two").extracting(StoredChunk::text).containsExactly("Opening hours are 9 to 5.");
    }

    @Test
    void theLimitsArePerTenantAndReplacingADocumentIsAlwaysAllowed() {
        for (int i = 1; i <= 8; i++) w.ingestion.ingestText("acme", "doc-" + i, "Text number " + i + ".", null, null, null, null);
        assertThatThrownBy(() -> w.ingestion.ingestText("acme", "doc-9", "One more.", null, null, null, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("8 documents");
        w.ingestion.ingestText("acme", "doc-3", "Replaced.", null, null, null, null);
        w.ingestion.ingestText("globex", "doc-1", "Another tenant has its own room.", null, null, null, null);
        int calls = w.embeddings.calls.size();
        assertThatThrownBy(() -> w.ingestion.ingestText("globex", "long", "word ".repeat(400), "fixed", 100, 0, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("limited to 12");
        assertThat(w.embeddings.calls).as("refused before anything is embedded").hasSize(calls);
        assertThatThrownBy(() -> w.ingestion.ingestText("globex", "empty", "# Only a title", null, null, null, null)).hasMessageContaining("nothing under them");
    }

    @Test
    void badInputIsRefusedBeforeAnythingIsEmbedded() {
        assertThatThrownBy(() -> w.ingestion.ingestText(null, "notes", "text", null, null, null, null)).hasMessageContaining("tenant");
        assertThatThrownBy(() -> w.ingestion.ingestText("acme", "my notes", "text", null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.ingestion.ingestText("acme", "notes", "", null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.ingestion.ingestText("acme", "notes", "text", "nope", null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> w.ingestion.documents(" ")).hasMessageContaining("tenant");
        assertThat(w.embeddings.calls).isEmpty();
    }

    @Test
    void theSampleGivesTwoTenantsADocumentOfTheSameNameAndCanBeAddedTwice() {
        List<Ingested> first = w.ingestion.ingestSample();
        assertThat(first).hasSize(7);
        assertThat(first).allSatisfy(i -> assertThat(i.strategy()).isEqualTo("headings"));
        assertThat(w.embeddings.calls).as("one embedding call per document").hasSize(7);
        assertThat(w.ingestion.documents("northwind")).extracting(DocumentInfo::source)
                .containsExactly("care-guide", "checkout-errors", "products", "returns-and-shipping", "spare-parts", "summit-club");
        assertThat(w.ingestion.documents("globex")).extracting(DocumentInfo::source).containsExactly("returns-and-shipping");
        assertThat(w.store.chunks("northwind", "spare-parts")).as("one chunk per part").hasSize(6);
        assertThat(w.store.chunks("northwind", "returns-and-shipping").get(0).text()).contains("45 days");
        assertThat(w.store.chunks("globex", "returns-and-shipping").get(0).text()).contains("14 days");
        List<Ingested> second = w.ingestion.ingestSample();
        assertThat(second.stream().mapToInt(Ingested::replacedChunks).sum()).isEqualTo(first.stream().mapToInt(Ingested::chunks).sum());
        assertThat(w.store.chunks("northwind", "spare-parts")).hasSize(6);
    }

    @Test
    void deletingRemovesOneTenantsDocumentAndAMissingOneIsNotAnError() {
        w.ingestion.ingestSample();
        assertThat(w.ingestion.delete("northwind", "returns-and-shipping").removedChunks()).isEqualTo(2);
        assertThat(w.ingestion.documents("northwind")).extracting(DocumentInfo::source).doesNotContain("returns-and-shipping");
        assertThat(w.ingestion.documents("globex")).hasSize(1);
        assertThat(w.ingestion.delete("northwind", "returns-and-shipping").removedChunks()).isZero();
    }
}
