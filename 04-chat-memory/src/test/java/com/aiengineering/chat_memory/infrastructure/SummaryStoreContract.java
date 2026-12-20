package com.aiengineering.chat_memory.infrastructure;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Summary;
import com.aiengineering.chat_memory.domain.port.SummaryStore;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** What every {@link SummaryStore} must do; run by the in-memory and the JDBC store. */
abstract class SummaryStoreContract {
    static final ConversationKey ASHA = new ConversationKey("asha", "c1");
    static final ConversationKey RAVI = new ConversationKey("ravi", "c1");

    abstract SummaryStore summaries();

    @Test
    void aConversationWithoutASummaryHasNoneAndDeletingNothingIsFine() {
        assertThat(summaries().find(ASHA)).isEqualTo(Summary.NONE);
        summaries().delete(ASHA);
    }

    @Test
    void savingReplacesTheOneSummaryOfAConversation() {
        summaries().save(ASHA, new Summary("The user is Asha.", 6));
        summaries().save(ASHA, new Summary("The user is Asha and lives in Chennai.", 12));
        assertThat(summaries().find(ASHA)).isEqualTo(new Summary("The user is Asha and lives in Chennai.", 12));
    }

    @Test
    void summariesAreSeparatePerUserAndDeleteRemovesOnlyOne() {
        summaries().save(ASHA, new Summary("asha's \"summary\"; drop table chat_memory_summary; --", 4));
        summaries().save(RAVI, new Summary("ravi's summary", 2));
        assertThat(summaries().find(ASHA).text()).isEqualTo("asha's \"summary\"; drop table chat_memory_summary; --");
        summaries().delete(ASHA);
        assertThat(summaries().find(ASHA)).isEqualTo(Summary.NONE);
        assertThat(summaries().find(RAVI)).isEqualTo(new Summary("ravi's summary", 2));
    }
}
