package com.aiengineering.observability;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * <b>14 - Observability and Cost</b> entry point (see module README; port 8094).
 * {@code @EnableConfigurationProperties} activates {@link PricingProperties}.
 */
@SpringBootApplication
@EnableConfigurationProperties(PricingProperties.class)
public class ObservabilityApplication {
    public static void main(String[] args) {
        SpringApplication.run(ObservabilityApplication.class, args);
    }
}
