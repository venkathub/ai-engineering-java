package com.aiengineering.llm_fundamentals.domain;

import com.aiengineering.llm_fundamentals.domain.model.ConversationRequest;
import com.aiengineering.llm_fundamentals.domain.model.Msg;
import com.aiengineering.llm_fundamentals.domain.rule.ConversationPolicy;
import com.aiengineering.llm_fundamentals.domain.rule.Inputs;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConversationPolicyTest {
    private static ConversationRequest req(String system, Integer max, Msg... m) {
        return new ConversationRequest(system, List.of(m), max);
    }

    private static final Msg USER = new Msg("user", "hi");
    private static final Msg BOT = new Msg("assistant", "hello");

    @Test
    void acceptsAHistoryEndingWithAUserTurn() {
        assertDoesNotThrow(() -> ConversationPolicy.validate(req("rules", 100, USER, BOT, USER)));
    }

    @Test
    void lastMessageMustBeFromTheUser() {
        assertEquals("The last message must be from the user.", assertThrows(IllegalArgumentException.class,
                () -> ConversationPolicy.validate(req(null, null, USER, BOT))).getMessage());
    }

    @Test
    void systemIsNotAllowedAsAMessageRole() {
        assertThrows(IllegalArgumentException.class, () -> ConversationPolicy.validate(req(null, null, new Msg("system", "x"), USER)));
    }

    @Test
    void rejectsEmptyOversizedAndOutOfRange() {
        assertThrows(IllegalArgumentException.class, () -> ConversationPolicy.validate(null));
        assertThrows(IllegalArgumentException.class, () -> ConversationPolicy.validate(new ConversationRequest(null, List.of(), null)));
        assertThrows(IllegalArgumentException.class, () -> ConversationPolicy.validate(req(null, null, new Msg("user", " "))));
        assertThrows(IllegalArgumentException.class, () -> ConversationPolicy.validate(req(null, 0, USER)));
        assertThrows(IllegalArgumentException.class, () -> ConversationPolicy.validate(req(null, ConversationPolicy.MAX_TOKENS_CAP + 1, USER)));
        assertThrows(IllegalArgumentException.class, () -> ConversationPolicy.validate(req("x".repeat(ConversationPolicy.MAX_SYSTEM + 1), null, USER)));
        assertThrows(IllegalArgumentException.class, () -> ConversationPolicy.validate(req(null, null, new Msg("user", "x".repeat(ConversationPolicy.MAX_CHARS_EACH + 1)))));
    }

    @Test
    void inputsValidateQuestionsRangesAndModelIds() {
        assertThrows(IllegalArgumentException.class, () -> Inputs.question(" ", 10));
        assertThrows(IllegalArgumentException.class, () -> Inputs.question("x".repeat(11), 10));
        assertThrows(IllegalArgumentException.class, () -> Inputs.temperature(1.5, 1));
        assertEquals(0.0, Inputs.temperature(0.0, 1));
        assertThrows(IllegalArgumentException.class, () -> Inputs.topP(0.0));
        assertNull(Inputs.modelId("  "));
        assertEquals("claude-sonnet-4-6", Inputs.modelId(" claude-sonnet-4-6 "));
        assertThrows(IllegalArgumentException.class, () -> Inputs.modelId("bad id/../x"));
    }
}
