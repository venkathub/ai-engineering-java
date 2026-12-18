package com.aiengineering.observability;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stops runaway spend.
 *
 * <ul>
 *   <li><b>What</b>: per-tenant daily budget check (in-memory demo; use Redis/DB in production).</li>
 *   <li><b>Why</b>: a bug or abusive user can generate a huge bill overnight.</li>
 *   <li><b>When</b>: before each LLM call; charge after.</li>
 *   <li><b>Where</b>: counters per tenant (reset daily - learner TODO).</li>
 *   <li><b>Who</b>: finance sets limits, on-call gets alerts.</li>
 *   <li><b>Which</b>: soft limit = alert, hard limit = reject with HTTP 429.</li>
 *   <li><b>How</b>: compare running total with limit.</li>
 * </ul>
 */
@Component
public class BudgetGuard {
    private static final Logger log = LoggerFactory.getLogger(BudgetGuard.class);


    private final Map<String, BigDecimal> spentToday = new ConcurrentHashMap<>();
    private final BigDecimal dailyLimitUsd = BigDecimal.valueOf(5); // TODO(learner): move to configuration

    public boolean allow(String tenantId) {
        boolean ok = spentToday.getOrDefault(tenantId, BigDecimal.ZERO).compareTo(dailyLimitUsd) < 0;
        log.debug("budget check tenant={} spent={} limit={} -> allowed={}", tenantId, spent(tenantId), dailyLimitUsd, ok);
        return ok;
    }

    public void charge(String tenantId, BigDecimal costUsd) {
        spentToday.merge(tenantId, costUsd, BigDecimal::add);
    }

    public BigDecimal spent(String tenantId) { return spentToday.getOrDefault(tenantId, BigDecimal.ZERO); }

    public BigDecimal limit() { return dailyLimitUsd; }
}
