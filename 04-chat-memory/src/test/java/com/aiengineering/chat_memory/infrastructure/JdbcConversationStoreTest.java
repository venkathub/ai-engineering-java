package com.aiengineering.chat_memory.infrastructure;

import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.port.ConversationStore;
import com.aiengineering.chat_memory.infrastructure.jdbc.JdbcConversationStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The real SQL of {@link JdbcConversationStore}, run against H2 in PostgreSQL mode: an in-process database, so no Docker is needed.
 * H2 is not Postgres; this proves the statements, the ordering, the isolation and the transaction. The live check runs on real Postgres.
 */
class JdbcConversationStoreTest extends ConversationStoreContract {
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private JdbcConversationStore store;

    @BeforeEach
    void freshDatabase() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:chat" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        store = new JdbcConversationStore(jdbc, tx);
    }

    @Override ConversationStore store() { return store; }

    @Test
    void itSaysWhatItIs() {
        assertThat(store.kind()).isEqualTo("jdbc");
    }

    @Test
    void historySurvivesANewStoreObjectOnTheSameDatabaseLikeARestart() {
        store.append(ASHA, List.of(Turn.user("My name is Asha."), Turn.assistant("Hello Asha.")));
        var afterRestart = new JdbcConversationStore(jdbc, tx);   // also proves creating the table twice is harmless
        assertThat(afterRestart.history(ASHA)).containsExactly(Turn.user("My name is Asha."), Turn.assistant("Hello Asha."));
    }

    @Test
    void aTurnIsWrittenCompletelyOrNotAtAll() {
        store.append(ASHA, List.of(Turn.user("q1"), Turn.assistant("a1")));
        // The second row breaks the NOT NULL rule: the first row of the same turn must be rolled back with it.
        assertThatThrownBy(() -> store.append(ASHA, List.of(Turn.user("q2"), new Turn(com.aiengineering.chat_memory.domain.model.Role.ASSISTANT, null))))
                .isInstanceOf(RuntimeException.class);
        assertThat(store.history(ASHA)).containsExactly(Turn.user("q1"), Turn.assistant("a1"));
    }

    @Test
    void oneRowPerMessageWithTheUserAndConversationOnEveryRow() {
        store.append(ASHA, List.of(Turn.user("q1"), Turn.assistant("a1")));
        assertThat(jdbc.queryForObject("select count(*) from chat_memory_turn where user_id = 'asha' and conversation_id = 'c1'", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForList("select role from chat_memory_turn order by id", String.class)).containsExactly("USER", "ASSISTANT");
    }
}
