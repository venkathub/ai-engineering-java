package com.aiengineering.chat_memory.infrastructure;

import com.aiengineering.chat_memory.domain.port.SummaryStore;
import com.aiengineering.chat_memory.infrastructure.jdbc.JdbcSummaryStore;
import com.aiengineering.chat_memory.infrastructure.memory.InMemorySummaryStore;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Both summary stores against the same contract. The JDBC one runs its real SQL on H2 in PostgreSQL mode. */
class SummaryStoresTest {
    @Nested
    class InMemory extends SummaryStoreContract {
        private final InMemorySummaryStore store = new InMemorySummaryStore();
        @Override SummaryStore summaries() { return store; }
    }

    @Nested
    class Jdbc extends SummaryStoreContract {
        private final DriverManagerDataSource ds = new DriverManagerDataSource("jdbc:h2:mem:sum" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        private final JdbcTemplate jdbc = new JdbcTemplate(ds);
        private final TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        private final JdbcSummaryStore store = new JdbcSummaryStore(jdbc, tx);
        @Override SummaryStore summaries() { return store; }

        @Test
        void thereIsNeverMoreThanOneRowPerConversationAndCreatingTheTableTwiceIsHarmless() {
            store.save(ASHA, new com.aiengineering.chat_memory.domain.model.Summary("one", 2));
            store.save(ASHA, new com.aiengineering.chat_memory.domain.model.Summary("two", 4));
            assertThat(jdbc.queryForObject("select count(*) from chat_memory_summary", Integer.class)).isEqualTo(1);
            assertThat(new JdbcSummaryStore(jdbc, tx).find(ASHA).text()).isEqualTo("two");
        }
    }
}
