package com.aiengineering.structured_output.application;

import com.aiengineering.structured_output.domain.model.StructuredMode;
import com.aiengineering.structured_output.domain.port.StructuredLlm;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Picks the {@link StructuredLlm} for a {@link StructuredMode}. The use cases stay the same in both modes: only the way the shape is enforced differs.
 * Which ENGINE answers (Spring AI, plain Java, official SDK) is a separate choice made by the engine switch, inside each of the two.
 */
@Component
public class StructuredLlms {
    private final StructuredLlm prompt;
    private final StructuredLlm nativeOutput;

    public StructuredLlms(StructuredLlm prompt, @Qualifier("nativeStructuredLlm") StructuredLlm nativeOutput) {
        this.prompt = prompt;
        this.nativeOutput = nativeOutput;
    }

    public StructuredLlm of(StructuredMode mode) {
        return mode == StructuredMode.NATIVE ? nativeOutput : prompt;
    }
}
