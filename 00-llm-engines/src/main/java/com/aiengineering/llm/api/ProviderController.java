package com.aiengineering.llm.api;

import com.aiengineering.llm.chat.ProviderSwitch;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Which PROVIDER answers (anthropic | openai), switchable without a restart; the twin of {@link EngineController}.
 * {@code GET /provider} lists it; {@code POST /provider {"provider":"openai"}} changes it for the whole running app (an unknown or unavailable name is a 400).
 * The engine (how the provider is reached) is chosen separately on {@code /engine}.
 */
@RestController
public class ProviderController {
    private final ProviderSwitch providers;

    public ProviderController(ProviderSwitch providers) {
        this.providers = providers;
    }

    @GetMapping("/provider")
    public Map<String, Object> provider() {
        return view();
    }

    @PostMapping("/provider")
    public Map<String, Object> select(@RequestBody Map<String, String> body) {
        providers.select(body == null ? null : body.get("provider"));
        return view();
    }

    private Map<String, Object> view() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("provider", providers.current());
        m.put("available", providers.available());
        m.put("labels", providers.labels());
        return m;
    }
}
