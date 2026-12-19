package com.aiengineering.llm_fundamentals.api;

import com.aiengineering.llm_fundamentals.application.ProviderRegistry;
import com.aiengineering.llm_fundamentals.domain.model.ProviderModelStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Which model does each provider use, and what happens when one is retired?
 * <ul>
 *   <li>{@code GET /lab/models/status}: the model in use, the configured one, and a notice or suggestion.</li>
 *   <li>{@code POST /lab/models/use?provider=openai&model=gpt-5-mini}: choose the model yourself (also how you accept a suggestion).</li>
 *   <li>{@code POST /lab/models/reset[?provider=openai]}: back to the configured model and forget a remembered replacement.</li>
 * </ul>
 * Under {@code /lab/}, so the access key and rate limit apply when they are set.
 */
@RestController
public class ProviderModelController {
    private final ProviderRegistry providers;

    public ProviderModelController(ProviderRegistry providers) {
        this.providers = providers;
    }

    @GetMapping("/lab/models/status")
    public List<ProviderModelStatus> status() {
        return providers.modelStatus();
    }

    @PostMapping("/lab/models/use")
    public List<ProviderModelStatus> use(@RequestParam String provider, @RequestParam String model) {
        providers.useModel(provider, model);
        return providers.modelStatus();
    }

    @PostMapping("/lab/models/reset")
    public List<ProviderModelStatus> reset(@RequestParam(required = false) String provider) {
        providers.resetModels(provider);
        return providers.modelStatus();
    }
}
