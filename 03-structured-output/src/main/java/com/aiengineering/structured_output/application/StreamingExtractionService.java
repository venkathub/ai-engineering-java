package com.aiengineering.structured_output.application;

import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.StreamEvent;
import com.aiengineering.structured_output.domain.model.Triage;
import com.aiengineering.structured_output.domain.port.StructuredStream;
import com.aiengineering.structured_output.domain.rule.ActionRules;
import com.aiengineering.structured_output.domain.rule.Inputs;
import com.aiengineering.structured_output.domain.rule.InvoiceRules;
import com.aiengineering.structured_output.domain.rule.TriageRules;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.function.Function;

/**
 * Streamed extraction: the same three use cases as the blocking endpoints, delivered as the model writes. The business rules run when the stream
 * has ended and the JSON parsed, exactly as in the blocking flow. There is NO retry on a stream (a retry would be a second stream), so a failed
 * rule is reported, not repeated: use the blocking endpoint with {@code retry} when you need that.
 */
@Service
public class StreamingExtractionService {
    private final StructuredStream stream;

    public StreamingExtractionService(StructuredStream stream) {
        this.stream = stream;
    }

    public Flux<StreamEvent> invoice(String text) {
        return run(InvoiceService.SYSTEM, Inputs.text(text), InvoiceData.class, false, v -> InvoiceRules.violations((InvoiceData) v));
    }

    public Flux<StreamEvent> triage(String message) {
        return run(TriageService.SYSTEM, Inputs.text(message), Triage.class, false, v -> TriageRules.violations((Triage) v));
    }

    @SuppressWarnings("unchecked")
    public Flux<StreamEvent> actions(String notes) {
        return run(ActionItemService.SYSTEM, Inputs.text(notes), ActionItem.class, true, v -> ActionRules.violations((List<ActionItem>) v));
    }

    /** Input is validated BEFORE the Flux is built, so a bad request is an ordinary 400, not a broken stream. */
    private Flux<StreamEvent> run(String system, String text, Class<?> type, boolean list, Function<Object, List<String>> rules) {
        return stream.stream(system, text, type, list).map(e -> {
            if (!(e instanceof StreamEvent.Parsed p)) return e;
            List<String> violations = rules.apply(p.value());
            return new StreamEvent.Result(p.value(), violations, violations.isEmpty(), p.usage());
        });
    }
}
