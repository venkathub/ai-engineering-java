package com.aiengineering.structured_output.api;

import com.aiengineering.structured_output.application.ActionItemService;
import com.aiengineering.structured_output.application.InvoiceService;
import com.aiengineering.structured_output.application.TriageService;
import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.Outcome;
import com.aiengineering.structured_output.domain.model.Triage;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The three typed-extraction endpoints. Each costs 1 model call, or 2 when {@code retry} is true and the first answer broke a rule.
 * <ul>
 *   <li>{@code POST /extract}: invoice text to {@code InvoiceData}.</li>
 *   <li>{@code POST /triage}: a support message to two enums and a summary.</li>
 *   <li>{@code POST /actions}: meeting notes to a list of action items.</li>
 * </ul>
 * {@code retry} is optional (missing means false). Boxed Boolean on purpose: a primitive would make a missing field a 400.
 */
@RestController
public class ExtractionController {
    public record ExtractRequest(String text, Boolean retry) {}
    public record TriageRequest(String message, Boolean retry) {}
    public record ActionsRequest(String notes, Boolean retry) {}

    private final InvoiceService invoices;
    private final TriageService triage;
    private final ActionItemService actions;

    public ExtractionController(InvoiceService invoices, TriageService triage, ActionItemService actions) {
        this.invoices = invoices;
        this.triage = triage;
        this.actions = actions;
    }

    @PostMapping("/extract")
    public Outcome<InvoiceData> extract(@RequestBody ExtractRequest r) {
        return invoices.extract(r.text(), Boolean.TRUE.equals(r.retry()));
    }

    @PostMapping("/triage")
    public Outcome<Triage> triage(@RequestBody TriageRequest r) {
        return triage.triage(r.message(), Boolean.TRUE.equals(r.retry()));
    }

    @PostMapping("/actions")
    public Outcome<List<ActionItem>> actions(@RequestBody ActionsRequest r) {
        return actions.extract(r.notes(), Boolean.TRUE.equals(r.retry()));
    }
}
