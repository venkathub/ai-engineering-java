package com.aiengineering.structured_output.domain.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * The target type for invoice extraction.
 * <ul>
 *   <li><b>What</b>: an immutable record; its field names and types become the JSON schema the model must follow.</li>
 *   <li><b>Why</b>: a typed object cannot be half-parsed prose. Field names act as instructions, so name them for the model too.</li>
 *   <li><b>Which</b>: {@code BigDecimal} for money (never double). Every field may be {@code null}: "not in the text" is a legal answer,
 *       and {@code InvoiceRules} decides whether a missing field is acceptable.</li>
 * </ul>
 */
public record InvoiceData(String vendor, String invoiceNumber, BigDecimal total, String currency, List<String> lineItems) {}
