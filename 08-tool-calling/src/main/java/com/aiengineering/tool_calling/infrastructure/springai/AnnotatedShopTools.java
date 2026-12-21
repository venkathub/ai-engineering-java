package com.aiengineering.tool_calling.infrastructure.springai;

import com.aiengineering.tool_calling.domain.port.ToolGate;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Five of the shop's tools the Spring AI way: a method with {@code @Tool} is a tool.
 * <ul>
 *   <li><b>The framework writes the definition</b>: the name and description come from the annotation, the JSON schema from the
 *       method's parameters. Compare it with the hand-written schema: there is no pattern for the order id and no limit on the
 *       amount, because a Java {@code String} and {@code double} do not say so.</li>
 *   <li><b>{@link ToolContext}</b> carries values from the application to the tool without showing them to the model. Here it
 *       carries the gate, which already knows who the customer is.</li>
 *   <li><b>Each method only forwards to the gate.</b> The framework would run whatever the method does; the argument check, the
 *       policy and the audit line happen because this method calls the same door as the hand-written loop.</li>
 * </ul>
 */
public class AnnotatedShopTools {
    static final String GATE = "gate";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Tool(name = "order_status", description = "Looks up one order of the signed-in customer by its id: product, total, refunds, status, delivery address and the customer's note.")
    public String orderStatus(@ToolParam(description = "The order id, in the form ORD-1001.") String orderId, ToolContext context) {
        return call(context, "order_status", JSON.createObjectNode().put("orderId", orderId));
    }

    @Tool(name = "find_orders", description = "Lists the orders of the signed-in customer: id, product and status. Use it when no order id is given.")
    public String findOrders(@ToolParam(required = false, description = "Only orders in this status: PROCESSING, SHIPPED, DELIVERED or CANCELLED. Leave out for all.") String status,
                             ToolContext context) {
        ObjectNode args = JSON.createObjectNode();
        if (status != null && !status.isBlank()) args.put("status", status);
        return call(context, "find_orders", args);
    }

    @Tool(name = "find_products", description = "Searches the catalogue by a word from the product name. Returns sku, name, price in euros and stock.")
    public String findProducts(@ToolParam(description = "One or two words from the product name, for example tent.") String query, ToolContext context) {
        return call(context, "find_products", JSON.createObjectNode().put("query", query));
    }

    @Tool(name = "cancel_order", description = "Asks for an order in status PROCESSING to be cancelled. It is not done at once: a person has to approve it.")
    public String cancelOrder(@ToolParam(description = "The order id, in the form ORD-1001.") String orderId,
                              @ToolParam(description = "Why the customer wants to cancel.") String reason, ToolContext context) {
        return call(context, "cancel_order", JSON.createObjectNode().put("orderId", orderId).put("reason", reason));
    }

    @Tool(name = "refund_order", description = "Refunds part or all of what was paid for one order. Small amounts at once, larger ones after a person approves, very large ones are refused.")
    public String refundOrder(@ToolParam(description = "The order id, in the form ORD-1001.") String orderId,
                              @ToolParam(description = "The amount in euros, as a number.") Double amountEuros,
                              @ToolParam(description = "Why the refund is given.") String reason, ToolContext context) {
        return call(context, "refund_order", JSON.createObjectNode().put("orderId", orderId).put("amountEuros", amountEuros).put("reason", reason));
    }

    private static String call(ToolContext context, String tool, ObjectNode arguments) {
        if (!(context.getContext().get(GATE) instanceof ToolGate gate)) throw new IllegalStateException("No gate in the tool context: the tool was not run.");
        return gate.call(tool, arguments.toString()).content();
    }
}
