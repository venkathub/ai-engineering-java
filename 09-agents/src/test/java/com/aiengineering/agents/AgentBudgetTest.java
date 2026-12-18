package com.aiengineering.agents;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class AgentBudgetTest {
    @Test void validBudgetAccepted() { assertEquals(8, new AgentBudget(8, 4000, Duration.ofSeconds(30)).maxSteps()); }
    @Test void zeroStepsRejected() { assertThrows(IllegalArgumentException.class, () -> new AgentBudget(0, 1, Duration.ofSeconds(1))); }
    @Test void zeroTimeoutRejected() { assertThrows(IllegalArgumentException.class, () -> new AgentBudget(1, 1, Duration.ZERO)); }
}
