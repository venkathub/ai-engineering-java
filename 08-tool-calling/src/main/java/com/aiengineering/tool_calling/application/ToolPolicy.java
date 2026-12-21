package com.aiengineering.tool_calling.application;

import com.aiengineering.tool_calling.domain.model.Decision;
import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.ToolKind;
import com.aiengineering.tool_calling.domain.model.Verdict;
import com.aiengineering.tool_calling.domain.port.Shop;
import com.aiengineering.tool_calling.domain.rule.Policy;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Step: may this request run? The rules are in {@link Policy}; this bean adds the one fact they need from the shop.
 * <ul>
 *   <li><b>The refund limits count per order, not per call.</b> Without that, five refunds of 20 euros would pass a 20 euro limit
 *       one by one. So the amount judged is what the order would have been refunded in total after this call.</li>
 * </ul>
 */
@Component
public class ToolPolicy {
    private final Shop shop;
    private final ToolDefaults defaults;

    public ToolPolicy(Shop shop, ToolDefaults defaults) {
        this.shop = shop;
        this.defaults = defaults;
    }

    public Verdict decide(String customer, ToolDef tool, JsonNode arguments) {
        if (tool != null && tool.kind() == ToolKind.WRITE && arguments.has("orderId")
                && shop.order(arguments.path("orderId").asString()).filter(o -> o.customer().equals(customer)).isEmpty()) {
            // Not this customer's order, or no such order. Nothing is put in front of a person for it: the tool gives its usual
            // "no such order" answer, the same for both cases. An amount the rules refuse is still refused here.
            Verdict byRule = Policy.decide(tool, arguments, defaults.refundAutoLimit(), defaults.refundApprovalLimit());
            return byRule.decision() == Decision.DENY ? byRule : new Verdict(Decision.ALLOW, "Nothing to approve: the tool checks the order itself.");
        }
        if (tool != null && tool.name().equals("refund_order")) {
            BigDecimal before = shop.order(arguments.path("orderId").asString()).filter(o -> o.customer().equals(customer)).map(o -> o.refunded()).orElse(BigDecimal.ZERO);
            if (before.signum() > 0) {
                BigDecimal after = before.add(arguments.path("amountEuros").decimalValue());
                Verdict onTotal = Policy.decide(tool, total(arguments, after), defaults.refundAutoLimit(), defaults.refundApprovalLimit());
                if (onTotal.decision() != Decision.ALLOW) {
                    return new Verdict(onTotal.decision(), onTotal.reason() + " This order already has " + before.toPlainString() + " euros refunded, and the limits count per order.");
                }
                return onTotal;
            }
        }
        return Policy.decide(tool, arguments, defaults.refundAutoLimit(), defaults.refundApprovalLimit());
    }

    private static JsonNode total(JsonNode arguments, BigDecimal amount) {
        return ((tools.jackson.databind.node.ObjectNode) arguments.deepCopy()).put("amountEuros", amount);
    }
}
