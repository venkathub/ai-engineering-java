package com.aiengineering.observability;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CostCalculatorTest {
    // Prices below are TEST VALUES only, not real provider prices.
    private final CostCalculator calc = new CostCalculator(new PricingProperties(
            Map.of("test-model", new PricingProperties.ModelPrice(new BigDecimal("2"), new BigDecimal("10")))));

    @Test void computesInputPlusOutput() {
        assertEquals(0, new BigDecimal("12").compareTo(calc.costUsd("test-model", 1_000_000, 1_000_000)));
    }
    @Test void unknownModelFailsLoudly() { assertThrows(IllegalArgumentException.class, () -> calc.costUsd("nope", 1, 1)); }
}
