package com.aiengineering.llm_fundamentals.domain.port;

import com.aiengineering.llm_fundamentals.domain.model.Completion;
import com.aiengineering.llm_fundamentals.domain.model.ProbeResult;
import java.util.List;

/** <b>Port</b>: apply or test sampling settings (temperature, top-p, top-k) on a named Claude model. */
public interface SamplingGateway {
    List<ProbeResult> probe(String model);

    Completion sample(String model, String prompt, Double temperature, Double topP, int maxTokens);
}
