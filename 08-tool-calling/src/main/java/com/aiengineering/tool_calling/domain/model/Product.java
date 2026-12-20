package com.aiengineering.tool_calling.domain.model;

import java.math.BigDecimal;

public record Product(String sku, String name, BigDecimal price, int stock) {}
