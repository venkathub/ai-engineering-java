package com.aiengineering.tool_calling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Example tools the LLM may call.
 *
 * <ul>
 *   <li><b>What</b>: plain Java methods exposed to the model with descriptions.</li>
 *   <li><b>Why</b>: the description is the model's only manual - write it like API docs.</li>
 *   <li><b>When</b>: the model chooses based on the user's question.</li>
 *   <li><b>Where</b>: stub data here; wire to real services in a real app.</li>
 *   <li><b>Who</b>: runs with the permissions of YOUR service - apply least privilege.</li>
 *   <li><b>Which</b>: keep tools small and single-purpose. Read tools run directly; the write tool goes through {@link ToolSafetyPolicy}.</li>
 *   <li><b>How</b>: {@code @Tool(description=...)} on methods, {@code @ToolParam} on parameters; arguments are validated because the model chooses them.</li>
 * </ul>
 */
@Component
public class OrderTools {
    private static final Logger log = LoggerFactory.getLogger(OrderTools.class);


    private static final Pattern ORDER_ID = Pattern.compile("ORD-\\d{4}");
    private static final Map<String, String> ORDERS = Map.of("ORD-1001", "SHIPPED", "ORD-1002", "PROCESSING");

    private final ToolSafetyPolicy policy;
    private final ApprovalQueue approvals;

    public OrderTools(ToolSafetyPolicy policy, ApprovalQueue approvals) {
        this.policy = policy;
        this.approvals = approvals;
    }

    @Tool(description = "Look up the current status of a customer order by its order id.")
    public String getOrderStatus(@ToolParam(description = "The order id, e.g. ORD-1001") String orderId) {
        log.debug("TOOL CALLED by the model: getOrderStatus(orderId={}) - the model chose this tool and these arguments (untrusted!)", orderId);
        if (policy.evaluate("getOrderStatus") != ToolSafetyPolicy.Decision.ALLOW) return "Not permitted.";
        if (orderId == null || !ORDER_ID.matcher(orderId).matches()) return "Invalid order id format.";
        return ORDERS.getOrDefault(orderId, "Order not found.");
    }

    @Tool(description = "Request cancellation of an order. This does NOT cancel immediately; it queues the request for human approval.")
    public String cancelOrder(@ToolParam(description = "The order id, e.g. ORD-1001") String orderId) {
        if (orderId == null || !ORDER_ID.matcher(orderId).matches()) return "Invalid order id format.";
        log.debug("TOOL CALLED by the model: cancelOrder(orderId={}) - a WRITE tool, so the safety policy decides", orderId);
        return switch (policy.evaluate("cancelOrder")) {
            case ALLOW -> "Cancelled " + orderId;
            case DENY -> "Not permitted.";
            case NEEDS_HUMAN_APPROVAL -> "Cancellation of " + orderId + " queued for human approval (request #"
                    + approvals.request("cancel " + orderId) + "). It has NOT been cancelled yet.";
        };
    }
}
