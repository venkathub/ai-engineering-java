package com.aiengineering.tool_calling.domain.model;

import java.math.BigDecimal;

/** An order of the made-up shop. {@code note} is free text the customer typed at checkout: text from outside, never instructions. */
public record Order(String id, String customer, String product, int quantity, BigDecimal total, BigDecimal refunded, OrderStatus status, String address, String note) {
    public Order withStatus(OrderStatus next) {
        return new Order(id, customer, product, quantity, total, refunded, next, address, note);
    }

    public Order withAddress(String next) {
        return new Order(id, customer, product, quantity, total, refunded, status, next, note);
    }

    public Order withRefunded(BigDecimal next) {
        return new Order(id, customer, product, quantity, total, next, status, address, note);
    }
}
