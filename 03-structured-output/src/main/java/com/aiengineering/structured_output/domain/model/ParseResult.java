package com.aiengineering.structured_output.domain.model;

import java.util.List;

/** Result of the free parse lab: could this text become an {@link InvoiceData}, and if not, why not? */
public record ParseResult(boolean ok, boolean fencesRemoved, InvoiceData invoice, String error, List<String> violations) {}
