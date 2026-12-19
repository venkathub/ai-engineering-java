package com.aiengineering.trace;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationFilter;
import org.springframework.ai.chat.observation.ChatModelObservationContext;

/**
 * Labels Spring AI's own chat spans with {@code app.llm.engine=springai}, so the API journal can say "via Spring AI".
 * <ul>
 *   <li><b>Why a filter</b>: Spring AI creates those observations and we cannot edit them; a filter sees each one when it finishes.</li>
 *   <li><b>Why by type, not by a global setting</b>: only spans Spring AI itself made are stamped. The plain and SDK engines stamp their own spans, and
 *       a direct provider call that bypasses Spring AI is never mislabelled.</li>
 * </ul>
 */
final class SpringAiEngineFilter implements ObservationFilter {
    @Override
    public Observation.Context map(Observation.Context context) {
        if (context instanceof ChatModelObservationContext) context.addLowCardinalityKeyValue(KeyValue.of("app.llm.engine", "springai"));
        return context;
    }
}
