package com.aiengineering.rag_advanced.infrastructure.vectorstore;

import com.aiengineering.rag_advanced.domain.model.DocumentInfo;
import com.aiengineering.rag_advanced.domain.model.Scored;
import com.aiengineering.rag_advanced.domain.model.StoredChunk;
import com.aiengineering.rag_advanced.domain.port.ChunkStore;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Supplier;

/**
 * <b>Adapter</b>: chunks in Postgres. One table (created by Spring AI: {@code id, content, metadata json, embedding vector(1536)}),
 * searched in two ways.
 * <ul>
 *   <li><b>Vector search</b> goes through Spring AI's {@link VectorStore}: the query is embedded and the rows are ordered by cosine
 *       distance. The tenant (and the source, when given) is a filter expression that Spring AI turns into a condition on the metadata
 *       column <i>inside the same SQL statement</i>, so another tenant's rows are never candidates.</li>
 *   <li><b>Keyword search</b> is Postgres full-text search, written here as SQL: {@code to_tsvector('english', content)} breaks the
 *       text into word stems, the query becomes "any of these words", and {@code ts_rank_cd} orders the matches. No model is called.
 *       Postgres would by default require <i>all</i> words of the query, which finds nothing for a whole sentence, so the words are
 *       joined with "or" and the ranking does the rest.</li>
 *   <li><b>Equal scores are common</b> (six part descriptions that all contain "part" once). They come back in document order, so the same
 *       question gives the same list after the documents were added again; ordering ties by the random row id would not.</li>
 *   <li><b>The words are cut to their stems once.</b> {@code plainto_tsquery} does it; its result is then cast to a query, not parsed
 *       again. Parsing it again would cut the stems a second time ("purchase" to "purchas" to "purcha") and match nothing.</li>
 *   <li><b>Values and SQL text</b>: in this class's own SQL, tenant, source and query are bind parameters, and the table name comes from
 *       configuration and is checked. The vector search is different: Spring AI writes the filter value, escaped, into its statement.
 *       So a tenant or source that is not a plain name (letters, digits, underscore, hyphen) never reaches it; the search is empty.</li>
 *   <li><b>No index on the text here</b>: the full-text vector is computed per row while searching, which is fine for a few hundred
 *       chunks. A real table gets a stored {@code tsvector} column with a GIN index.</li>
 *   <li><b>Database errors</b> become one fixed sentence for the caller; a driver's own message names host, table and SQL. The real
 *       error goes to the server log.</li>
 * </ul>
 */
@Component
public class PgVectorChunkStore implements ChunkStore {
    private final VectorStore vectors;
    private final JdbcTemplate jdbc;
    private final String table;

    public PgVectorChunkStore(VectorStore vectors, JdbcTemplate jdbc, @Value("${spring.ai.vectorstore.pgvector.table-name}") String table) {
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
    public List<Scored> vector(String tenant, String source, String query, int k) {
        if (!ChunkDocuments.plainName(tenant) || (source != null && !ChunkDocuments.plainName(source))) return List.of();
        FilterExpressionBuilder is = new FilterExpressionBuilder();
        Filter.Expression only = source == null ? is.eq(ChunkDocuments.TENANT, tenant).build()
                : is.and(is.eq(ChunkDocuments.TENANT, tenant), is.eq(ChunkDocuments.SOURCE, source)).build();
        return database(() -> {
            List<Document> found = vectors.similaritySearch(SearchRequest.builder().query(query).topK(k).similarityThresholdAll().filterExpression(only).build());
            return found == null ? List.<Scored>of() : found.stream().map(ChunkDocuments::toScored).filter(s -> s.score() > 0).toList();
        });
    }

    @Override
    public List<Scored> keyword(String tenant, String source, String query, int k) {
        String sql = "WITH q AS (SELECT replace(plainto_tsquery('english', ?)::text, ' & ', ' | ')::tsquery AS words) "
                + "SELECT id::text AS id, content, metadata->>'source' AS source, (metadata->>'index')::int AS idx, coalesce(metadata->>'section', '') AS section, "
                + "metadata->>'context' AS context, ts_rank_cd(to_tsvector('english', content), q.words) AS score "
                + "FROM " + table + ", q WHERE metadata->>'tenant' = ? AND (?::text IS NULL OR metadata->>'source' = ?) "
                + "AND to_tsvector('english', content) @@ q.words ORDER BY score DESC, source, idx LIMIT ?";
        return database(() -> jdbc.query(sql, (row, n) -> {
            String content = row.getString("content");
            String context = row.getString("context");
            return new Scored(new StoredChunk(row.getString("id"), tenant, row.getString("source"), row.getInt("idx"), row.getString("section"), content,
                    context == null || context.isEmpty() ? content : context), row.getDouble("score"));
        }, query, tenant, source, source, k));
    }

    @Override
    public List<DocumentInfo> documents(String tenant) {
        return database(() -> jdbc.query("SELECT metadata->>'source' AS source, count(*) AS chunks, coalesce(sum(length(content)), 0) AS characters FROM " + table
                        + " WHERE metadata->>'tenant' = ? AND metadata->>'source' IS NOT NULL GROUP BY 1 ORDER BY 1",
                (row, n) -> new DocumentInfo(tenant, row.getString("source"), row.getInt("chunks"), row.getInt("characters")), tenant));
    }

    @Override
    public List<StoredChunk> chunks(String tenant, String source) {
        return database(() -> jdbc.query("SELECT id::text AS id, content, (metadata->>'index')::int AS idx, coalesce(metadata->>'section', '') AS section, "
                        + "metadata->>'context' AS context FROM " + table + " WHERE metadata->>'tenant' = ? AND metadata->>'source' = ? ORDER BY idx, id",
                (row, n) -> {
                    String content = row.getString("content");
                    String context = row.getString("context");
                    return new StoredChunk(row.getString("id"), tenant, source, row.getInt("idx"), row.getString("section"), content,
                            context == null || context.isEmpty() ? content : context);
                }, tenant, source));
    }

    @Override
    public void remove(List<String> ids) {
        if (ids.isEmpty()) return;
        database(() -> {
            vectors.delete(ids);
            return null;
        });
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(PgVectorChunkStore.class);

    /** Runs one piece of database work. An embedding failure inside it passes through unchanged; only a database failure is reworded. */
    private static <T> T database(Supplier<T> work) {
        try {
            return work.get();
        } catch (DataAccessException hidden) {
            LOG.warn("Database call failed", hidden);
            throw new IllegalStateException("The vector database could not be reached or refused the request. Is Postgres running?");
        }
    }
}
