package com.aiengineering.chat_memory.infrastructure;

import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.port.ConversationStore;
import com.aiengineering.chat_memory.infrastructure.memory.InMemoryConversationStore;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryConversationStoreTest extends ConversationStoreContract {
    private final InMemoryConversationStore store = new InMemoryConversationStore();

    @Override ConversationStore store() { return store; }

    @Test
    void itSaysWhatItIs() {
        assertThat(store.kind()).isEqualTo("memory");
    }

    @Test
    void parallelAppendsToOneConversationLoseNothingAndKeepEachTurnTogether() throws Exception {
        int writers = 8, perWriter = 50;
        var pool = Executors.newFixedThreadPool(writers);
        var start = new CountDownLatch(1);
        for (int w = 0; w < writers; w++) {
            int id = w;
            pool.submit(() -> {
                start.await();
                for (int i = 0; i < perWriter; i++) store.append(ASHA, List.of(Turn.user("q" + id + "-" + i), Turn.assistant("a" + id + "-" + i)));
                return null;
            });
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        List<Turn> all = store.history(ASHA);
        assertThat(all).hasSize(writers * perWriter * 2);
        for (int i = 0; i < all.size(); i += 2) {
            assertThat(all.get(i + 1).text()).as("answer follows its own question").isEqualTo("a" + all.get(i).text().substring(1));
        }
    }
}
