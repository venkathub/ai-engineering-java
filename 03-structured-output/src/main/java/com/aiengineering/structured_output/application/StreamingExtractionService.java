package com.aiengineering.structured_output.application;

import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.StreamEvent;
import com.aiengineering.structured_output.domain.model.Triage;
import com.aiengineering.structured_output.domain.model.Usage;
import com.aiengineering.structured_output.domain.port.StructuredStream;
import com.aiengineering.structured_output.domain.rule.ActionRules;
import com.aiengineering.structured_output.domain.rule.Inputs;
import com.aiengineering.structured_output.domain.rule.InvoiceRules;
import com.aiengineering.structured_output.domain.rule.RetryMessage;
import com.aiengineering.structured_output.domain.rule.TriageRules;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.function.Function;

/**
 * Streamed extraction: the same three use cases as the blocking endpoints, delivered as the model writes. The business rules run when the stream
 * has ended and the JSON parsed, exactly as in the blocking flow.
 * <p>
 * <b>Retry</b> (opt-in, like the blocking endpoints): if the first stream finishes but breaks a rule, a {@link StreamEvent.Retry} event is sent and
 * a SECOND stream starts, with the problems named to the model ({@link RetryMessage}). At most {@value #MAX_ATTEMPTS} attempts, because each costs tokens
 * and time. Only a RULE failure is retried: a refusal, a token limit or a failed model call is reported as a problem (asking again would not help,
 * or would repeat a failure the reader should see). The usage in the final result is the SUM of the attempts.
 */
@Service
public class StreamingExtractionService {
    public static final int MAX_ATTEMPTS = ValidatingExtractor.MAX_ATTEMPTS;

    private final StructuredStream stream;

    public StreamingExtractionService(StructuredStream stream) {
        this.stream = stream;
    }

    public Flux<StreamEvent> invoice(String text) {
        return invoice(text, false);
    }

    public Flux<StreamEvent> invoice(String text, boolean retry) {
        return run(InvoiceService.SYSTEM, Inputs.text(text), InvoiceData.class, false, retry, v -> InvoiceRules.violations((InvoiceData) v));
    }

    public Flux<StreamEvent> triage(String message) {
        return triage(message, false);
    }

    public Flux<StreamEvent> triage(String message, boolean retry) {
        return run(TriageService.SYSTEM, Inputs.text(message), Triage.class, false, retry, v -> TriageRules.violations((Triage) v));
    }

    public Flux<StreamEvent> actions(String notes) {
        return actions(notes, false);
    }

    @SuppressWarnings("unchecked")
    public Flux<StreamEvent> actions(String notes, boolean retry) {
        return run(ActionItemService.SYSTEM, Inputs.text(notes), ActionItem.class, true, retry, v -> ActionRules.violations((List<ActionItem>) v));
    }

    /** Input is validated BEFORE the Flux is built, so a bad request is an ordinary 400, not a broken stream. */
    private Flux<StreamEvent> run(String system, String text, Class<?> type, boolean list, boolean retry, Function<Object, List<String>> rules) {
        return attempt(system, text, text, type, list, retry, rules, 1, Usage.NONE);
    }

    private Flux<StreamEvent> attempt(String system, String original, String message, Class<?> type, boolean list, boolean retry,
                                      Function<Object, List<String>> rules, int number, Usage before) {
        return stream.stream(system, message, type, list).concatMap(e -> {
            if (!(e instanceof StreamEvent.Parsed p)) return Flux.just(e);
            List<String> violations = rules.apply(p.value());
            Usage total = before.plus(p.usage());
            if (violations.isEmpty() || !retry || number >= MAX_ATTEMPTS) {
                return Flux.<StreamEvent>just(new StreamEvent.Result(p.value(), violations, violations.isEmpty(), total, number));
            }
            return Flux.<StreamEvent>just(new StreamEvent.Retry(violations, total))
                    .concatWith(attempt(system, original, RetryMessage.build(original, violations), type, list, true, rules, number + 1, total));
        });
    }
}
