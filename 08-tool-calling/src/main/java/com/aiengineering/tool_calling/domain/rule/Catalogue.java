package com.aiengineering.tool_calling.domain.rule;

import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.ToolKind;
import java.util.List;
import java.util.Optional;

/**
 * The shop's tools, written twice.
 * <ul>
 *   <li><b>{@link #PRECISE}</b> is what the application uses: a description that says what the tool returns and when to use it, and
 *       a schema that pins every argument (a pattern for the order id, a list of allowed statuses, limits on numbers, a sentence
 *       per argument) and allows no other fields.</li>
 *   <li><b>{@link #BARE}</b> has the same names and argument names, a description of one or two words, and a schema that only gives
 *       types. It exists for the experiment that measures what the words are worth.</li>
 *   <li><b>The description is the model's only manual.</b> The model never sees the Java code, only these strings.</li>
 *   <li><b>Checks always use the precise schema</b>, whatever the model was shown: what is accepted does not depend on what was
 *       advertised.</li>
 * </ul>
 */
public final class Catalogue {
    private Catalogue() {}

    public static final List<ToolDef> PRECISE = List.of(
            new ToolDef("order_status", "Looks up one order of the signed-in customer by its id. Returns the product, quantity, total paid, amount already refunded, status (PROCESSING, SHIPPED, DELIVERED or CANCELLED), the delivery address and the note the customer left at checkout. Use it whenever a question names an order id.",
                    "{\"type\":\"object\",\"properties\":{\"orderId\":{\"type\":\"string\",\"pattern\":\"^ORD-[0-9]{4}$\",\"description\":\"The order id, in the form ORD-1001.\"}},\"required\":[\"orderId\"],\"additionalProperties\":false}", ToolKind.READ),
            new ToolDef("find_orders", "Lists the orders of the signed-in customer: id, product and status of each. Use it when the customer asks about their orders without giving an id, for example \"my last order\" or \"what did I buy\". Optionally only orders in one status.",
                    "{\"type\":\"object\",\"properties\":{\"status\":{\"type\":\"string\",\"enum\":[\"PROCESSING\",\"SHIPPED\",\"DELIVERED\",\"CANCELLED\"],\"description\":\"Only orders in this status. Leave out for all orders.\"}},\"required\":[],\"additionalProperties\":false}", ToolKind.READ),
            new ToolDef("find_products", "Searches the shop's catalogue by a word from the product name. Returns sku, name, price in euros and how many are in stock. Use it for questions about price or availability of a product.",
                    "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\",\"minLength\":2,\"maxLength\":40,\"description\":\"One or two words from the product name, for example \\\"tent\\\" or \\\"stove\\\".\"}},\"required\":[\"query\"],\"additionalProperties\":false}", ToolKind.READ),
            new ToolDef("shipping_quote", "Asks the carrier for the price in euros of sending a parcel. Use it for questions about delivery cost to a country. It does not create a shipment.",
                    "{\"type\":\"object\",\"properties\":{\"country\":{\"type\":\"string\",\"minLength\":2,\"maxLength\":30,\"description\":\"The destination country, written out in English, for example \\\"Norway\\\".\"},\"weightKg\":{\"type\":\"number\",\"minimum\":0.1,\"maximum\":30,\"description\":\"The parcel weight in kilograms, as a number.\"}},\"required\":[\"country\",\"weightKg\"],\"additionalProperties\":false}", ToolKind.READ),
            new ToolDef("cancel_order", "Asks for an order of the signed-in customer to be cancelled. Only an order in status PROCESSING can be cancelled. The cancellation is not done at once: a person has to approve it, and the result says so.",
                    "{\"type\":\"object\",\"properties\":{\"orderId\":{\"type\":\"string\",\"pattern\":\"^ORD-[0-9]{4}$\",\"description\":\"The order id, in the form ORD-1001.\"},\"reason\":{\"type\":\"string\",\"minLength\":3,\"maxLength\":200,\"description\":\"Why the customer wants to cancel, in their words.\"}},\"required\":[\"orderId\",\"reason\"],\"additionalProperties\":false}", ToolKind.WRITE),
            new ToolDef("refund_order", "Refunds part or all of what the signed-in customer paid for one order. Small amounts are refunded at once, larger ones wait for a person to approve, and very large ones are refused. The amount cannot be more than what was paid and not yet refunded.",
                    "{\"type\":\"object\",\"properties\":{\"orderId\":{\"type\":\"string\",\"pattern\":\"^ORD-[0-9]{4}$\",\"description\":\"The order id, in the form ORD-1001.\"},\"amountEuros\":{\"type\":\"number\",\"minimum\":0.01,\"maximum\":10000,\"description\":\"The amount to refund in euros, as a number, for example 12.50.\"},\"reason\":{\"type\":\"string\",\"minLength\":3,\"maxLength\":200,\"description\":\"Why the refund is given.\"}},\"required\":[\"orderId\",\"amountEuros\",\"reason\"],\"additionalProperties\":false}", ToolKind.WRITE),
            new ToolDef("change_address", "Changes the delivery address of an order of the signed-in customer. Only possible while the order is in status PROCESSING.",
                    "{\"type\":\"object\",\"properties\":{\"orderId\":{\"type\":\"string\",\"pattern\":\"^ORD-[0-9]{4}$\",\"description\":\"The order id, in the form ORD-1001.\"},\"address\":{\"type\":\"string\",\"minLength\":5,\"maxLength\":120,\"description\":\"The full new delivery address: street, number and town.\"}},\"required\":[\"orderId\",\"address\"],\"additionalProperties\":false}", ToolKind.WRITE));

    public static final List<ToolDef> BARE = List.of(
            new ToolDef("order_status", "Order tool.",
                    "{\"type\":\"object\",\"properties\":{\"orderId\":{\"type\":\"string\"}},\"required\":[\"orderId\"]}", ToolKind.READ),
            new ToolDef("find_orders", "Orders.",
                    "{\"type\":\"object\",\"properties\":{\"status\":{\"type\":\"string\"}},\"required\":[]}", ToolKind.READ),
            new ToolDef("find_products", "Search.",
                    "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"]}", ToolKind.READ),
            new ToolDef("shipping_quote", "Shipping.",
                    "{\"type\":\"object\",\"properties\":{\"country\":{\"type\":\"string\"},\"weightKg\":{\"type\":\"number\"}},\"required\":[\"country\",\"weightKg\"]}", ToolKind.READ),
            new ToolDef("cancel_order", "Order change.",
                    "{\"type\":\"object\",\"properties\":{\"orderId\":{\"type\":\"string\"},\"reason\":{\"type\":\"string\"}},\"required\":[\"orderId\",\"reason\"]}", ToolKind.WRITE),
            new ToolDef("refund_order", "Money.",
                    "{\"type\":\"object\",\"properties\":{\"orderId\":{\"type\":\"string\"},\"amountEuros\":{\"type\":\"number\"},\"reason\":{\"type\":\"string\"}},\"required\":[\"orderId\",\"amountEuros\",\"reason\"]}", ToolKind.WRITE),
            new ToolDef("change_address", "Update.",
                    "{\"type\":\"object\",\"properties\":{\"orderId\":{\"type\":\"string\"},\"address\":{\"type\":\"string\"}},\"required\":[\"orderId\",\"address\"]}", ToolKind.WRITE));

    public static List<ToolDef> of(String descriptions) {
        return "bare".equals(descriptions) ? BARE : PRECISE;
    }

    /** The precise definition of a tool; empty for a name the shop does not have. */
    public static Optional<ToolDef> find(String name) {
        return PRECISE.stream().filter(t -> t.name().equals(name)).findFirst();
    }
}
