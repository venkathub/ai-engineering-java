package com.aiengineering.structured_output.domain.rule;

import com.aiengineering.structured_output.domain.model.InvoiceData;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Business rules for an extracted invoice. A parseable reply is NOT a correct reply: the model may omit or invent values.
 * Fail closed: any violation means "do not trust this, retry or send to a human".
 */
public final class InvoiceRules {
    private static final Pattern ISO_CURRENCY = Pattern.compile("[A-Z]{3}");

    private InvoiceRules() {}

    public static List<String> violations(InvoiceData d) {
        List<String> v = new ArrayList<>();
        if (d == null) return List.of("nothing was extracted");
        if (blank(d.vendor())) v.add("vendor is missing");
        if (blank(d.invoiceNumber())) v.add("invoiceNumber is missing");
        if (d.total() == null) v.add("total is missing");
        else if (d.total().compareTo(BigDecimal.ZERO) < 0) v.add("total must not be negative");
        if (blank(d.currency())) v.add("currency is missing");
        else if (!ISO_CURRENCY.matcher(d.currency()).matches()) v.add("currency must be a 3-letter ISO code such as USD");
        return v;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
