package com.aiengineering.chat_memory.infrastructure.jdbc;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Summary;
import com.aiengineering.chat_memory.domain.port.SummaryStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * <b>Adapter</b>: one summary row per conversation in {@code chat_memory_summary}, the partner of {@link JdbcConversationStore}.
 * <b>Save</b> is delete-then-insert inside one transaction: plain SQL that every database understands, and a reader never sees a
 * conversation with two summaries or a half-written one. Values are bind parameters, as everywhere.
 */
@Component
@ConditionalOnProperty(name = "app.memory.store", havingValue = "jdbc", matchIfMissing = true)
public class JdbcSummaryStore implements SummaryStore {
    static final String CREATE_TABLE = """
            create table if not exists chat_memory_summary (
              user_id          varchar(64) not null,
              conversation_id  varchar(64) not null,
              covered_messages integer     not null,
              content          text        not null,
              updated_at       timestamp   not null default current_timestamp,
              primary key (user_id, conversation_id)
            )""";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public JdbcSummaryStore(JdbcTemplate jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
        jdbc.execute(CREATE_TABLE);
    }

    @Override
    public Summary find(ConversationKey key) {
        List<Summary> found = jdbc.query("select content, covered_messages from chat_memory_summary where user_id = ? and conversation_id = ?",
                (rs, i) -> new Summary(rs.getString("content"), rs.getInt("covered_messages")), key.user(), key.id());
        return found.isEmpty() ? Summary.NONE : found.get(0);
    }

    @Override
    public void save(ConversationKey key, Summary summary) {
        tx.executeWithoutResult(status -> {
            jdbc.update("delete from chat_memory_summary where user_id = ? and conversation_id = ?", key.user(), key.id());
            jdbc.update("insert into chat_memory_summary (user_id, conversation_id, covered_messages, content) values (?, ?, ?, ?)",
                    key.user(), key.id(), summary.coveredMessages(), summary.text());
        });
    }

    @Override
    public void delete(ConversationKey key) {
        jdbc.update("delete from chat_memory_summary where user_id = ? and conversation_id = ?", key.user(), key.id());
    }
}
