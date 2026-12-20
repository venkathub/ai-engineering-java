package com.aiengineering.tool_calling.application;

import com.aiengineering.tool_calling.domain.model.ToolFailure;
import com.aiengineering.tool_calling.domain.model.ToolOutput;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Runs one tool that has passed the argument check and the policy.
 * <ul>
 *   <li><b>Name to code is a fixed list</b> written here. A tool name from the model is never used to find a method by reflection
 *       or to build a command.</li>
 *   <li><b>A failure is a result.</b> A {@link ToolFailure} carries a sentence for the model; the request goes on and the model
 *       can react. Any other exception is a bug: it is logged, and the model gets one fixed sentence without details.</li>
 * </ul>
 */
@Component
public class ToolRunner {
    private static final Logger LOG = LoggerFactory.getLogger(ToolRunner.class);
    private final ShopTools tools;

    public ToolRunner(ShopTools tools) {
        this.tools = tools;
    }

    public ToolOutput run(String customer, String tool, JsonNode args) {
        try {
            return switch (tool) {
                case "order_status" -> tools.orderStatus(customer, args);
                case "find_orders" -> tools.findOrders(customer, args);
                case "find_products" -> tools.findProducts(customer, args);
                case "shipping_quote" -> tools.shippingQuote(customer, args);
                case "cancel_order" -> tools.cancelOrder(customer, args);
                case "refund_order" -> tools.refundOrder(customer, args);
                case "change_address" -> tools.changeAddress(customer, args);
                default -> ToolOutput.failed("There is no tool named " + tool + ".");
            };
        } catch (ToolFailure known) {
            return ToolOutput.failed(known.getMessage());
        } catch (RuntimeException bug) {
            LOG.warn("Tool {} failed unexpectedly", tool, bug);
            return ToolOutput.failed("The tool failed for an internal reason. It was not done.");
        }
    }
}
