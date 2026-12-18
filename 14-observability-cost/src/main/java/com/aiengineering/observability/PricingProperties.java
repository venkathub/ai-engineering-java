package com.aiengineering.observability;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Price table loaded from configuration (application.yml), NOT hard-coded.
 *
 * <ul>
 *   <li><b>What</b>: USD per 1,000,000 tokens, input and output, per model name.</li>
 *   <li><b>Why</b>: providers change prices; finance must own the numbers.</li>
 *   <li><b>How</b>: fill {@code app.pricing.models.<model>.input/output} from the provider's CURRENT pricing page.</li>
 * </ul>
 */
@ConfigurationProperties(prefix = "app.pricing")
public record PricingProperties(Map<String, ModelPrice> models) {
    public record ModelPrice(BigDecimal input, BigDecimal output) {}
}
