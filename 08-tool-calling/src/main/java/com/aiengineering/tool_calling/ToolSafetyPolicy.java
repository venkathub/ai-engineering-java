package com.aiengineering.tool_calling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Decides whether a tool call may run.
 *
 * <ul>
 *   <li><b>What</b>: allow / deny / require-human-approval per tool.</li>
 *   <li><b>Why</b>: prompt injection can trick a model into calling dangerous tools.</li>
 *   <li><b>When</b>: immediately before executing any tool.</li>
 *   <li><b>Where</b>: called inside each tool method (a ToolCallback decorator is the more scalable design).</li>
 *   <li><b>Who</b>: security + business owners define risk levels.</li>
 *   <li><b>Which</b>: READ = allow; WRITE/DESTRUCTIVE = human approval; unknown tool = deny (deny by default).</li>
 *   <li><b>How</b>: static classification table. TODO(learner): also inspect argument values (e.g. refund amount over a limit).</li>
 * </ul>
 */
@Component
public class ToolSafetyPolicy {
    private static final Logger log = LoggerFactory.getLogger(ToolSafetyPolicy.class);


    public enum Decision { ALLOW, DENY, NEEDS_HUMAN_APPROVAL }

    private static final Map<String, Decision> TABLE = Map.of(
            "getOrderStatus", Decision.ALLOW,
            "cancelOrder", Decision.NEEDS_HUMAN_APPROVAL);

    public Decision evaluate(String toolName) {
        Decision d = TABLE.getOrDefault(toolName, Decision.DENY);
        log.debug("safety policy: tool={} -> {} (unknown tools are denied by default)", toolName, d);
        return d;
    }
}
