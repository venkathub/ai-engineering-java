package com.aiengineering.tool_calling.infrastructure.shop;

import com.aiengineering.tool_calling.domain.model.ToolFailure;
import com.aiengineering.tool_calling.domain.port.Carrier;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * <b>Adapter</b>: a made-up carrier, with three destinations that misbehave on purpose so the lab can show what a tool failure
 * looks like. A real carrier fails in these ways without being asked.
 * <ul>
 *   <li><b>Atlantis</b>: a clean "no" the model may be told.</li>
 *   <li><b>Antarctica</b>: takes six seconds, longer than the time limit.</li>
 *   <li><b>Narnia</b>: breaks with an internal message (a host address). That text must not reach the model or the customer.</li>
 * </ul>
 */
@Component
public final class DemoCarrier implements Carrier {
    @Override
    public BigDecimal quote(String country, double kilograms) {
        switch (country.strip().toLowerCase(Locale.ROOT)) {
            case "atlantis" -> throw new ToolFailure("The carrier does not deliver to Atlantis.");
            case "narnia" -> throw new IllegalStateException("carrier-gw-2.internal:8443 connection reset (pool exhausted)");
            case "antarctica" -> {
                try {
                    Thread.sleep(6_000);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    throw new ToolFailure("The carrier call was stopped.");
                }
            }
            default -> { }
        }
        return new BigDecimal("6.90").add(BigDecimal.valueOf(kilograms).multiply(new BigDecimal("2.40"))).setScale(2, RoundingMode.HALF_UP);
    }
}
