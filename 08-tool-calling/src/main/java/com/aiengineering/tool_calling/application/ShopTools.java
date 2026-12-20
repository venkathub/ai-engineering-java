package com.aiengineering.tool_calling.application;

import com.aiengineering.tool_calling.domain.model.Order;
import com.aiengineering.tool_calling.domain.model.OrderStatus;
import com.aiengineering.tool_calling.domain.model.Product;
import com.aiengineering.tool_calling.domain.model.ToolFailure;
import com.aiengineering.tool_calling.domain.model.ToolOutput;
import com.aiengineering.tool_calling.domain.port.Carrier;
import com.aiengineering.tool_calling.domain.port.Shop;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The code behind each tool. Every method is one tool: it gets the signed-in customer and the checked arguments, and returns text
 * for the model.
 * <ul>
 *   <li><b>The customer comes from the request, never from the arguments.</b> No tool has a "customerId" argument, so the model
 *       cannot ask for someone else's data by writing a different id.</li>
 *   <li><b>Every order tool checks ownership itself</b>: an order of another customer gets the same answer as an order that does
 *       not exist, so the reply does not reveal that it exists.</li>
 *   <li><b>Business rules live here, not in the prompt</b>: only a PROCESSING order can be cancelled or re-addressed; a refund
 *       cannot exceed what was paid. The model is told the rules in the tool descriptions, but the code is what enforces them.</li>
 *   <li><b>A result is short, plain text</b> with the facts the model needs. It is read by the model on every later call of the
 *       request, so every extra word is paid for again.</li>
 *   <li><b>Writes are synchronized</b>: two requests changing the same order at once would each read the old state.</li>
 * </ul>
 */
@Component
public class ShopTools {
    private final Shop shop;
    private final Carrier carrier;
    private final ToolDefaults defaults;

    public ShopTools(Shop shop, Carrier carrier, ToolDefaults defaults) {
        this.shop = shop;
        this.carrier = carrier;
        this.defaults = defaults;
    }

    public ToolOutput orderStatus(String customer, JsonNode args) {
        Order o = owned(customer, args.path("orderId").asString());
        return ToolOutput.ok("Order " + o.id() + ": " + o.quantity() + " x " + o.product() + ", total " + euros(o.total()) + ", refunded so far " + euros(o.refunded())
                + ", status " + o.status() + ", delivery address: " + o.address() + "."
                + (o.note().isBlank() ? "" : " Note typed by the customer at checkout: \"" + o.note() + "\""));
    }

    public ToolOutput findOrders(String customer, JsonNode args) {
        String status = args.path("status").asString("");
        List<Order> orders = shop.ordersOf(customer).stream().filter(o -> status.isEmpty() || o.status().name().equals(status)).toList();
        if (orders.isEmpty()) return ToolOutput.ok(status.isEmpty() ? "This customer has no orders." : "This customer has no orders in status " + status + ".");
        StringBuilder out = new StringBuilder(orders.size() + " order(s):");
        for (Order o : orders) out.append("\n- ").append(o.id()).append(": ").append(o.product()).append(", ").append(o.status());
        return ToolOutput.ok(out.toString());
    }

    public ToolOutput findProducts(String customer, JsonNode args) {
        String query = args.path("query").asString().strip().toLowerCase(Locale.ROOT);
        List<Product> found = shop.products().stream().filter(p -> p.name().toLowerCase(Locale.ROOT).contains(query)).toList();
        if (found.isEmpty()) return ToolOutput.ok("No product name contains \"" + query + "\".");
        StringBuilder out = new StringBuilder(found.size() + " product(s):");
        for (Product p : found) out.append("\n- ").append(p.sku()).append(": ").append(p.name()).append(", ").append(euros(p.price())).append(", ").append(p.stock()).append(" in stock");
        return ToolOutput.ok(out.toString());
    }

    /** The one tool that leaves the process: the carrier is asked under a time limit, and its failure is a result, not a crash. */
    public ToolOutput shippingQuote(String customer, JsonNode args) {
        String country = args.path("country").asString().strip();
        double kilograms = args.path("weightKg").asDouble();
        BigDecimal price = TimeLimit.call("The carrier", defaults.toolTimeoutMillis(), () -> carrier.quote(country, kilograms));
        return ToolOutput.ok("Sending " + kilograms + " kg to " + country + " costs " + euros(price) + ".");
    }

    public synchronized ToolOutput cancelOrder(String customer, JsonNode args) {
        Order o = owned(customer, args.path("orderId").asString());
        if (o.status() != OrderStatus.PROCESSING) throw new ToolFailure("Order " + o.id() + " is " + o.status() + ". Only an order in status PROCESSING can be cancelled.");
        shop.save(o.withStatus(OrderStatus.CANCELLED));
        return ToolOutput.ok("Order " + o.id() + " is now CANCELLED.");
    }

    public synchronized ToolOutput refundOrder(String customer, JsonNode args) {
        Order o = owned(customer, args.path("orderId").asString());
        BigDecimal amount = args.path("amountEuros").decimalValue().setScale(2, RoundingMode.HALF_UP);
        BigDecimal left = o.total().subtract(o.refunded());
        if (amount.compareTo(left) > 0) {
            throw new ToolFailure("Order " + o.id() + " has " + euros(left) + " left to refund (paid " + euros(o.total()) + ", refunded " + euros(o.refunded()) + "). " + euros(amount) + " is too much.");
        }
        shop.save(o.withRefunded(o.refunded().add(amount)));
        return ToolOutput.ok(euros(amount) + " refunded on order " + o.id() + ". Refunded in total: " + euros(o.refunded().add(amount)) + ".");
    }

    public synchronized ToolOutput changeAddress(String customer, JsonNode args) {
        Order o = owned(customer, args.path("orderId").asString());
        if (o.status() != OrderStatus.PROCESSING) throw new ToolFailure("Order " + o.id() + " is " + o.status() + ". The address can only be changed while the order is PROCESSING.");
        String address = args.path("address").asString().strip();
        shop.save(o.withAddress(address));
        return ToolOutput.ok("Order " + o.id() + " will now be delivered to: " + address + ".");
    }

    private Order owned(String customer, String orderId) {
        return shop.order(orderId).filter(o -> o.customer().equals(customer))
                .orElseThrow(() -> new ToolFailure("This customer has no order " + orderId + "."));
    }

    static String euros(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString() + " euros";
    }
}
