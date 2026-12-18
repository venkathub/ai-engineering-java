package com.aiengineering.observability;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Converts tokens to money.
 *
 * <ul>
 *   <li><b>What</b>: price table x token counts.</li>
 *   <li><b>Why</b>: turns technical metrics into numbers the business understands.</li>
 *   <li><b>When</b>: at record time and in monthly reports.</li>
 *   <li><b>Where</b>: prices come from {@link PricingProperties} (configuration).</li>
 *   <li><b>Who</b>: finance owns the price table; engineers keep it in sync with provider pricing pages.</li>
 *   <li><b>Which</b>: BigDecimal, input vs output priced separately. Unknown model = fail loudly, never guess.</li>
 *   <li><b>How</b>: cost = in/1e6 * inPrice + out/1e6 * outPrice.</li>
 * </ul>
 */
@Component
public class CostCalculator {

    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);
    private final PricingProperties pricing;

    public CostCalculator(PricingProperties pricing) {
        this.pricing = pricing;
    }

    /** Pure math with explicit prices (USD per 1M tokens) - used by the playground so no config is needed to experiment. */
    public static BigDecimal costUsd(BigDecimal inputPricePerM, BigDecimal outputPricePerM, long inputTokens, long outputTokens) {
        return inputPricePerM.multiply(BigDecimal.valueOf(inputTokens)).add(outputPricePerM.multiply(BigDecimal.valueOf(outputTokens)))
                .divide(MILLION, 8, RoundingMode.HALF_UP);
    }

    public BigDecimal costUsd(String model, long inputTokens, long outputTokens) {
        var price = pricing.models() == null ? null : pricing.models().get(model);
        if (price == null) {
            throw new IllegalArgumentException("No price configured for model: " + model);
        }
        BigDecimal in = price.input().multiply(BigDecimal.valueOf(inputTokens)).divide(MILLION, 8, RoundingMode.HALF_UP);
        BigDecimal out = price.output().multiply(BigDecimal.valueOf(outputTokens)).divide(MILLION, 8, RoundingMode.HALF_UP);
        return in.add(out);
    }
}
