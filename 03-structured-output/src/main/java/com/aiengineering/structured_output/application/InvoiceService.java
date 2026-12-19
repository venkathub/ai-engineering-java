package com.aiengineering.structured_output.application;

import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.Outcome;
import com.aiengineering.structured_output.domain.model.StructuredMode;
import com.aiengineering.structured_output.domain.rule.Inputs;
import com.aiengineering.structured_output.domain.rule.InvoiceRules;
import org.springframework.stereotype.Service;

/**
 * Invoice text in, typed {@link InvoiceData} out.
 * <b>Why</b> a model: layouts vary too much for regex. <b>Why</b> the rules: the output is untrusted input. <b>Which</b> prompt line matters most:
 * "use null when absent", otherwise models invent plausible values.
 */
@Service
public class InvoiceService {
    static final String SYSTEM = "Extract invoice fields from the user's text. Use ISO 4217 currency codes. "
            + "Do not invent values: use null for anything the text does not state. Money is a plain number without symbols.";

    private final StructuredLlms llms;
    private final ValidatingExtractor loop;

    public InvoiceService(StructuredLlms llms, ValidatingExtractor loop) {
        this.llms = llms;
        this.loop = loop;
    }

    public Outcome<InvoiceData> extract(String text, boolean retry) {
        return extract(text, retry, StructuredMode.PROMPT);
    }

    public Outcome<InvoiceData> extract(String text, boolean retry, StructuredMode mode) {
        String clean = Inputs.text(text);
        var llm = llms.of(mode);
        return loop.run(clean, retry, msg -> llm.one(SYSTEM, msg, InvoiceData.class), InvoiceRules::violations).inMode(mode);
    }
}
