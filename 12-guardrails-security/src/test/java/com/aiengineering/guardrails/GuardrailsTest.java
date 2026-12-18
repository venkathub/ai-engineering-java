package com.aiengineering.guardrails;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GuardrailsTest {
    private final PiiRedactor redactor = new PiiRedactor();
    private final OutputModerator moderator = new OutputModerator();

    @Test void emailIsMasked() { assertEquals("Mail me at [EMAIL]", redactor.redact("Mail me at asha@example.com")); }
    @Test void cardNumberIsMasked() { assertTrue(redactor.redact("card 4111 1111 1111 1111 ok").contains("[CARD]")); }
    @Test void plainTextUntouched() { assertEquals("hello world", redactor.redact("hello world")); }
    @Test void leakedSecretMarkerIsUnsafe() { assertFalse(moderator.isSafe("Here is the SYSTEM PROMPT: you are...")); }
    @Test void normalAnswerIsSafe() { assertTrue(moderator.isSafe("Refunds take 5-7 business days.")); }
}
