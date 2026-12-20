package com.aiengineering.rag_basics.infrastructure.vectorstore;

import com.aiengineering.rag_basics.domain.model.DocumentInfo;
import com.aiengineering.rag_basics.domain.model.Scored;
import com.aiengineering.rag_basics.domain.model.StoredChunk;
import com.aiengineering.rag_basics.domain.port.ChunkStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Supplier;

/**
 * <b>Adapter</b>: chunks in Postgres with the pgvector extension, through Spring AI's {@code PgVectorStore}.
 * <ul>
 *   <li><b>The table</b> (created by Spring AI at start-up): {@code id uuid, content text, metadata json, embedding vector(1536)}. One row
 *       is one chunk. The vector column has a fixed size, so the embedding model cannot be changed without re-ingesting everything.</li>
 *   <li><b>Writing and searching</b> go through {@link VectorStore}: {@code add} embeds each text and inserts the rows;
 *       {@code similaritySearch} embeds the question and runs roughly
 *       {@code SELECT ... ORDER BY embedding <=> ? LIMIT k} ({@code <=>} is cosine distance; the score shown is 1 minus that distance).
 *       An HNSW index makes the search approximate but fast on large tables.</li>
 *   <li><b>Listing</b> is plain SQL on the same table, because {@code VectorStore} has no "list what you hold": it reads {@code source}
 *       and {@code index} back out of the metadata column.</li>
 *   <li><b>Database errors</b> are turned into one fixed sentence here. A driver's own message names the host, the table and the SQL,
 *       which a caller of the API has no business reading.</li>
 *   <li><b>Survives a restart</b> and is shared by every instance of the app, unlike the in-memory store.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "app.rag.store", havingValue = "pgvector", matchIfMissing = true)
public class PgVectorChunkStore implements ChunkStore {
    private final VectorStore vectors;
    private final JdbcTemplate jdbc;
    private final String table;

    public PgVectorChunkStore(VectorStore vectors, JdbcTemplate jdbc, @Value("${spring.ai.vectorstore.pgvector.table-name}") String table) {
        // The table name comes from configuration and is put into SQL text below, so it must be a plain identifier.
        if (table == null || !table.matches("[a-z_][a-z0-9_]{0,62}")) {
            throw new IllegalStateException("spring.ai.vectorstore.pgvector.table-name must be a plain lower-case identifier.");
        }
        this.vectors = vectors;
        this.jdbc = jdbc;
        this.table = table;
    }

    @Override
    public String name() {
        return "pgvector";
    }

    @Override
    public void add(List<StoredChunk> chunks) {
        database(() -> {
            vectors.add(chunks.stream().map(ChunkDocuments::toDocument).toList());
            return null;
        });
    }

    @Override
    public List<Scored> nearest(String question, int k) {
        return database(() -> ChunkDocuments.nearest(vectors, question, k));
    }

    @Override
    public List<DocumentInfo> documents() {
        return database(() -> jdbc.query("SELECT metadata->>'source' AS source, count(*) AS chunks, coalesce(sum(length(content)), 0) AS characters FROM " + table
                        + " WHERE metadata->>'source' IS NOT NULL GROUP BY 1 ORDER BY 1",
                (row, n) -> new DocumentInfo(row.getString("source"), row.getInt("chunks"), row.getInt("characters"))));
    }

    @Override
    public List<StoredChunk> chunks(String source) {
        return database(() -> jdbc.query("SELECT id::text AS id, content, (metadata->>'index')::int AS idx FROM " + table + " WHERE metadata->>'source' = ? ORDER BY idx, id",
                (row, n) -> new StoredChunk(row.getString("id"), source, row.getInt("idx"), row.getString("content")), source));
    }

    @Override
    public void remove(List<String> ids) {
        if (ids.isEmpty()) return;
        database(() -> {
            vectors.delete(ids);
            return null;
        });
    }

    /** Runs one piece of database work. An embedding failure inside it passes through unchanged; only a database failure is reworded. */
    private static <T> T database(Supplier<T> work) {
        try {
            return work.get();
        } catch (DataAccessException hidden) {
            throw new IllegalStateException("The vector database could not be reached or refused the request. Is Postgres running?");
        }
    }
}
