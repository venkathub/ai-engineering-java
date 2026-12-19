package com.aiengineering.structured_output.application;

import com.aiengineering.structured_output.domain.model.Outcome;
import com.aiengineering.structured_output.domain.model.Triage;
import com.aiengineering.structured_output.domain.port.StructuredLlm;
import com.aiengineering.structured_output.domain.rule.Inputs;
import com.aiengineering.structured_output.domain.rule.TriageRules;
import org.springframework.stereotype.Service;

/** Classification into closed sets (enums). The enum in the schema is the strongest hint; an unknown value fails parsing and triggers a retry. */
@Service
public class TriageService {
    static final String SYSTEM = "You triage customer support messages. Choose the single best category and a priority. "
            + "HIGH = money lost, outage or security risk; MEDIUM = something broken with a workaround; LOW = question or feedback. "
            + "The summary is one short sentence in your own words.";

    private final StructuredLlm llm;
    private final ValidatingExtractor loop;

    public TriageService(StructuredLlm llm, ValidatingExtractor loop) {
        this.llm = llm;
        this.loop = loop;
    }

    public Outcome<Triage> triage(String message, boolean retry) {
        String clean = Inputs.text(message);
        return loop.run(clean, retry, msg -> llm.one(SYSTEM, msg, Triage.class), TriageRules::violations);
    }
}
