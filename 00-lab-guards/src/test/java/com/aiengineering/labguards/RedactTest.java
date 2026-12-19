package com.aiengineering.labguards;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Keys must never reach a response, whichever provider's format they have. */
class RedactTest {
    @Test
    void keysOfEveryKnownShapeAreHiddenFromMessages() {
        for (String key : new String[]{"sk-abcdef123456", "sk-proj-ABCDEFGH12345678", "sk-ant-api03-ABCDEFGHIJKLMNOP", "oc_sk_1a2b3c4d5e6f7788", "sk-live-abc123456789"}) {
            assertThat(Redact.message(new IllegalStateException("upstream said key " + key + " is invalid")))
                    .as(key).doesNotContain(key).contains("[key redacted]");
        }
    }
}
