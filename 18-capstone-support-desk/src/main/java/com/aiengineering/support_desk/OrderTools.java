package com.aiengineering.support_desk;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Read-only order lookup tool (stub data).
 *
 * <ul>
 *   <li><b>What</b>: lets the assistant fetch an order's status.</li>
 *   <li><b>Why</b>: RAG knows policies; only a tool knows live order data.</li>
 *   <li><b>When</b>: the model calls it when a customer asks about a specific order.</li>
 *   <li><b>Where</b>: replace the map with a repository/API client.</li>
 *   <li><b>Who</b>: runs with service permissions - learner TODO: check the order belongs to the signed-in customer.</li>
 *   <li><b>Which</b>: arguments come from the model = untrusted; validate the format first.</li>
 *   <li><b>How</b>: {@code @Tool} + strict validation.</li>
 * </ul>
 */
@Component
public class OrderTools {
    private static final Logger log = LoggerFactory.getLogger(OrderTools.class);


    private static final Pattern ORDER_ID = Pattern.compile("ORD-\\d{4}");
    private static final Map<String, String> ORDERS = Map.of("ORD-1001", "SHIPPED, arriving in 2 days", "ORD-1002", "PROCESSING");

    @Tool(description = "Look up the status of a customer order by order id such as ORD-1001.")
    public String getOrderStatus(@ToolParam(description = "Order id, format ORD-1234") String orderId) {
        log.debug("TOOL CALLED by the model: getOrderStatus(orderId={})", orderId);
        if (orderId == null || !ORDER_ID.matcher(orderId).matches()) return "Invalid order id format.";
        return ORDERS.getOrDefault(orderId, "Order not found.");
    }
}
