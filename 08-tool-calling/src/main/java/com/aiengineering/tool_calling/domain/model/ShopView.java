package com.aiengineering.tool_calling.domain.model;

import java.util.List;

/** What one customer may see of the shop: their own orders, and the catalogue. */
public record ShopView(Customer customer, List<Order> orders, List<Product> products) {}
