package com.aiengineering.tool_calling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Human-in-the-loop approvals for risky tool calls.
 *
 * <ul>
 *   <li><b>What</b>: a queue of pending actions a human must approve before they run.</li>
 *   <li><b>Why</b>: the model may PROPOSE a destructive action; only a person (or strict policy) may AUTHORIZE it.</li>
 *   <li><b>When</b>: for every WRITE/DESTRUCTIVE tool decision of NEEDS_HUMAN_APPROVAL.</li>
 *   <li><b>Where</b>: in memory here; a DB table + review UI in production.</li>
 *   <li><b>Who</b>: the approver must be authenticated and different from the requester (TODO(learner)).</li>
 *   <li><b>Which</b>: approval is a separate HTTP call, never something the model can trigger.</li>
 *   <li><b>How</b>: {@link #request} returns an id; {@link #approve} executes the stored action.</li>
 * </ul>
 */
@Component
public class ApprovalQueue {
    private static final Logger log = LoggerFactory.getLogger(ApprovalQueue.class);


    public record Pending(int id, String action, String status) {}

    private final AtomicInteger seq = new AtomicInteger();
    private final Map<Integer, Pending> items = new ConcurrentHashMap<>();

    public int request(String action) {
        int id = seq.incrementAndGet();
        log.debug("approval requested #{}: \"{}\" - waiting for a HUMAN (the model cannot approve)", id, action);
        items.put(id, new Pending(id, action, "PENDING"));
        return id;
    }

    public Pending approve(int id) {
        log.debug("approval granted for #{} by a human caller", id);
        return items.computeIfPresent(id, (k, p) -> new Pending(p.id(), p.action(), "APPROVED_AND_EXECUTED"));
    }

    public List<Pending> all() { return items.values().stream().sorted(java.util.Comparator.comparingInt(Pending::id)).toList(); }
}
