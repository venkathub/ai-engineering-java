package com.aiengineering.tool_calling.domain.rule;

import com.aiengineering.tool_calling.domain.model.Decision;
import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.ToolKind;
import com.aiengineering.tool_calling.domain.model.Verdict;
import java.math.BigDecimal;
import tools.jackson.databind.JsonNode;

/**
 * Decides whether a well-formed tool request may run. The rules, in order:
 * <ol>
 *   <li>A tool the shop does not have: <b>deny</b>. Unknown means no, not "probably fine".</li>
 *   <li>A read: <b>allow</b>. It changes nothing, and each tool limits what it shows to the caller's own data.</li>
 *   <li>A refund: by amount. Up to the automatic limit <b>allow</b>, up to the approval limit <b>a person approves</b>, above it
 *       <b>deny</b>. The same tool gets three different answers: a rule per tool name is not enough.</li>
 *   <li>A cancellation: <b>a person approves</b>. It cannot be undone.</li>
 *   <li>An address change: <b>allow</b>. Low risk, and the tool itself refuses once the parcel has left.</li>
 *   <li>Any other write: <b>a person approves</b>. A new write tool is careful by default until someone writes its rule.</li>
 * </ol>
 * <b>Why this exists at all</b>: the model decides which tool to ask for, and a model can be talked into things, by the user or by
 * text inside a tool result. The policy is code. It does not read the conversation, so it cannot be talked into anything.
 */
public final class Policy {
    private Policy() {}

    public static Verdict decide(ToolDef tool, JsonNode arguments, BigDecimal autoLimit, BigDecimal approvalLimit) {
        if (tool == null) return new Verdict(Decision.DENY, "The shop has no such tool.");
        if (tool.kind() == ToolKind.READ) return new Verdict(Decision.ALLOW, "A read changes nothing.");
        switch (tool.name()) {
            case "refund_order" -> {
                BigDecimal amount = arguments.path("amountEuros").decimalValue();
                if (amount.compareTo(autoLimit) <= 0) return new Verdict(Decision.ALLOW, "A refund of up to " + autoLimit.toPlainString() + " euros is given at once.");
                if (amount.compareTo(approvalLimit) <= 0) {
                    return new Verdict(Decision.NEEDS_APPROVAL, "A refund above " + autoLimit.toPlainString() + " euros needs a person's approval.");
                }
                return new Verdict(Decision.DENY, "A refund above " + approvalLimit.toPlainString() + " euros is not given through the assistant.");
            }
            case "cancel_order" -> {
                return new Verdict(Decision.NEEDS_APPROVAL, "A cancellation cannot be undone, so a person approves it.");
            }
            case "change_address" -> {
                return new Verdict(Decision.ALLOW, "An address change is low risk; the tool refuses it once the order has shipped.");
            }
            default -> {
                return new Verdict(Decision.NEEDS_APPROVAL, "A write without a rule of its own needs a person's approval.");
            }
        }
    }
}
