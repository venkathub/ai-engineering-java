package com.aiengineering.structured_output.application;

import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.ParseResult;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.domain.port.JsonCodec;
import com.aiengineering.structured_output.domain.rule.Inputs;
import com.aiengineering.structured_output.domain.rule.InvoiceRules;
import com.aiengineering.structured_output.domain.rule.Json;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * The failure-mode lab (free): paste any text a model might reply and see whether it parses into an {@link InvoiceData}.
 * <b>Why</b>: real replies arrive with fences, trailing prose, wrong types and unknown enum values. Seeing each failure teaches why the retry loop exists.
 */
@Service
public class ParseService {
    private final JsonCodec codec;

    public ParseService(JsonCodec codec) {
        this.codec = codec;
    }

    public ParseResult parse(String raw) {
        String text = Inputs.text(raw);
        boolean fenced = Json.hasFence(text);
        try {
            InvoiceData invoice = codec.read(Json.stripFences(text), InvoiceData.class);
            return new ParseResult(true, fenced, invoice, null, InvoiceRules.violations(invoice));
        } catch (UnparseableOutput e) {
            return new ParseResult(false, fenced, null, e.getMessage(), List.of());
        }
    }
}
