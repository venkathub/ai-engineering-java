package com.aiengineering.structured_output;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.util.List;

/**
 * Target type the LLM must fill.
 *
 * <ul>
 *   <li><b>What</b>: an immutable record describing an invoice.</li>
 *   <li><b>Why</b>: records give Spring AI a schema; field names act as instructions to the model.</li>
 *   <li><b>When</b>: used by {@link InvoiceExtractor}.</li>
 *   <li><b>Where</b>: domain layer - no AI imports except validation, so it stays testable.</li>
 *   <li><b>Who</b>: owned by the business domain, not the AI team.</li>
 *   <li><b>Which</b>: BigDecimal for money, never double.</li>
 *   <li><b>How</b>: Bean Validation annotations; checked by {@link OutputValidator}.</li>
 * </ul>
 */
public record InvoiceData(
        @NotBlank String vendor,
        @NotBlank String invoiceNumber,
        @PositiveOrZero BigDecimal total,
        @NotBlank String currency,
        List<String> lineItems) {
}
