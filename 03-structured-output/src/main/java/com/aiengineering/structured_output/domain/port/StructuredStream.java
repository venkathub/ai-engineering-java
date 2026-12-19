package com.aiengineering.structured_output.domain.port;

import com.aiengineering.structured_output.domain.model.StreamEvent;
import reactor.core.publisher.Flux;

/**
 * <b>Port</b>: ask for a typed value and receive the reply AS IT IS WRITTEN. Emits {@link StreamEvent.Delta}s, then one {@link StreamEvent.Parsed}
 * or one {@link StreamEvent.Problem}. Only the provider-native path can do this safely: the JSON is complete and valid only when the stream ends,
 * so nothing may be parsed or used before then.
 */
public interface StructuredStream {
    /** @param list true = the reply is a list of {@code type} (travels as {@code {"items":[...]}}); the parsed value is then a {@code List} */
    Flux<StreamEvent> stream(String system, String user, Class<?> type, boolean list);
}
