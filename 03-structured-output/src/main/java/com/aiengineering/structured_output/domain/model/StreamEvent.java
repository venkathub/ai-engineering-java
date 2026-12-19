package com.aiengineering.structured_output.domain.model;

import java.util.List;

/**
 * What a streamed extraction reports, in order: many {@link Delta}s (raw JSON text as it arrives), then ONE of {@link Result} or {@link Problem}.
 * {@link Parsed} is what the model port emits once the stream ended and the text parsed; the service turns it into a {@link Result} after the business rules ran.
 */
public sealed interface StreamEvent {
    /** A piece of the reply text. It is a fragment of JSON, not valid JSON by itself, until the stream ends. */
    record Delta(String text) implements StreamEvent {}

    /** The stream finished and the text parsed into the target type. */
    record Parsed(Object value, Usage usage) implements StreamEvent {}

    /** The final answer: parsed value, the rule violations (empty = valid) and the tokens. There is no retry on a stream. */
    record Result(Object value, List<String> violations, boolean valid, Usage usage, int attempts) implements StreamEvent {
        /** A single-attempt result. */
        public Result(Object value, List<String> violations, boolean valid, Usage usage) {
            this(value, violations, valid, usage, 1);
        }
    }
    /**
     * The first attempt finished but broke a rule, and a retry was asked for: a SECOND stream starts, with these problems named to the model. A reader must
     * throw away the text it has shown so far (it belongs to the failed attempt). Sent only when {@code retry} is on.
     */
    record Retry(List<String> violations, Usage usage) implements StreamEvent {}

    /** The stream ended without a usable value (refusal, token limit, cut-off or invalid JSON, upstream failure). */
    record Problem(String message) implements StreamEvent {}
}
