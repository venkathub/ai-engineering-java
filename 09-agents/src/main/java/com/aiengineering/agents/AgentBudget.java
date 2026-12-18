package com.aiengineering.agents;

import java.time.Duration;

/**
 * Hard limits for one agent run.
 *
 * <ul>
 *   <li><b>What</b>: max steps, max tokens, max wall-clock time.</li>
 *   <li><b>Why</b>: agents can loop forever and burn money; budgets are the circuit breaker.</li>
 *   <li><b>When</b>: checked before every loop iteration.</li>
 *   <li><b>Where</b>: passed into {@link AgentLoop#run}.</li>
 *   <li><b>Who</b>: finance/platform set defaults; callers may request less, never more.</li>
 *   <li><b>Which</b>: start strict (e.g. 8 steps, 30s) and loosen with evidence.</li>
 *   <li><b>How</b>: immutable record.</li>
 * </ul>
 */
public record AgentBudget(int maxSteps, int maxTokens, Duration timeout) {
    public AgentBudget {
        if (maxSteps <= 0 || maxTokens <= 0 || timeout == null || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("Budget values must be positive");
        }
    }
}
