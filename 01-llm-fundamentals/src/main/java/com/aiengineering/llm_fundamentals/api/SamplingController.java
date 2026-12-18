package com.aiengineering.llm_fundamentals.api;

import com.aiengineering.llm_fundamentals.application.SamplingService;
import com.aiengineering.llm_fundamentals.domain.model.Completion;
import com.aiengineering.llm_fundamentals.domain.model.ProbeResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Temperature / top-p endpoints. See {@link SamplingService} for why there are four different paths. */
@RestController
public class SamplingController {
    private final SamplingService sampling;

    public SamplingController(SamplingService sampling) {
        this.sampling = sampling;
    }

    /** Same prompt at 0.0 and 1.0 through Spring AI (a no-op on current Claude models: Spring AI drops the setting). */
    @GetMapping("/lab/temperature")
    public Map<String, String> temperature(@RequestParam String q) {
        return sampling.springAiDemo(q);
    }

    /** Which sampling parameters does this model accept? One tiny request per parameter. */
    @GetMapping("/lab/sampling-probe")
    public List<ProbeResult> probe(@RequestParam(required = false) String model) {
        return sampling.probe(model);
    }

    /** One Claude call WITH temperature or top-p applied (direct HTTP; Spring AI would drop them). */
    @GetMapping("/lab/claude-sampling")
    public Completion claude(@RequestParam String q, @RequestParam(required = false) String model,
                             @RequestParam(required = false) Double temperature, @RequestParam(required = false) Double topP) {
        return sampling.claude(q, model, temperature, topP);
    }

    /** One OpenAI call with a real temperature (0 to 2) and optional top-p. */
    @GetMapping("/lab/openai-sampling")
    public Completion openAi(@RequestParam String q, @RequestParam double temperature, @RequestParam(required = false) Double topP) {
        return sampling.openAi(q, temperature, topP);
    }
}
