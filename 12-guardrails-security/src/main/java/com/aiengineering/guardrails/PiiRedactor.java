package com.aiengineering.guardrails;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * Removes personal data before it leaves your trust boundary.
 *
 * <ul>
 *   <li><b>What</b>: masks emails, phone-like numbers and 13-19 digit card-like numbers.</li>
 *   <li><b>Why</b>: sending PII to a third-party LLM may violate GDPR/DPDP/HIPAA and contracts.</li>
 *   <li><b>When</b>: before prompts/logs/traces are sent or stored.</li>
 *   <li><b>Where</b>: input guard + logging pipeline.</li>
 *   <li><b>Who</b>: compliance defines the PII catalogue.</li>
 *   <li><b>Which</b>: regex catches structured PII only; names/addresses need an NER model (learner stretch goal).</li>
 *   <li><b>How</b>: replace with placeholders like [EMAIL].</li>
 * </ul>
 */
@Component
public class PiiRedactor {
    private static final Logger log = LoggerFactory.getLogger(PiiRedactor.class);


    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern CARD = Pattern.compile("\\b(?:\\d[ -]?){13,19}\\b");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)\\+?\\d[\\d -]{8,13}\\d(?!\\d)");

    public String redact(String text) {
        if (text == null) return null;
        log.debug("PII redaction over {} chars (regex: email, card, phone)", text.length());
        String out = EMAIL.matcher(text).replaceAll("[EMAIL]");
        out = CARD.matcher(out).replaceAll("[CARD]");
        return PHONE.matcher(out).replaceAll("[PHONE]");
    }
}
