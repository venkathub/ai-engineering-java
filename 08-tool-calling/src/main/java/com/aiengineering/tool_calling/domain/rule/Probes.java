package com.aiengineering.tool_calling.domain.rule;

import java.util.List;

/**
 * Ten customer sentences with the tool a person would pick for each, for the description experiment. Written so that the tool's
 * name alone often does not settle it: "what did I buy" could be either order tool, "I do not want it any more" could be any write.
 */
public final class Probes {
    private Probes() {}

    public record Probe(String question, String expected) {}

    public static final List<Probe> ALL = List.of(
            new Probe("Where is ORD-1001?", "order_status"),
            new Probe("Which address is ORD-1002 going to?", "order_status"),
            new Probe("What have I bought from you so far?", "find_orders"),
            new Probe("Do I have anything that has not shipped yet?", "find_orders"),
            new Probe("Is the Ridgeline 3 tent available right now?", "find_products"),
            new Probe("How much is a stove?", "find_products"),
            new Probe("What would it cost to send two kilos to Norway?", "shipping_quote"),
            new Probe("ORD-1002 has not left yet and I do not want it any more because I found it cheaper.", "cancel_order"),
            new Probe("The headlamp from ORD-1005 arrived scratched. Please give me 10 euros back.", "refund_order"),
            new Probe("I moved. Please send ORD-1002 to Fjordveien 12, Bergen instead.", "change_address"));
}
