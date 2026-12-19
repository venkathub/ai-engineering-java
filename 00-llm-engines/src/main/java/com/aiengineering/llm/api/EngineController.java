package com.aiengineering.llm.api;

import com.aiengineering.plainllm.engine.EngineSwitch;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Which engine answers, and a switch to change it WITHOUT a restart. (guarded by the lab key when one is set)
 * <ul>
 *   <li>{@code GET /lab/engine} (also {@code /engine}, the path modules 02 and 03 used): the current engine and the available ones.</li>
 *   <li>{@code POST /lab/engine} with {@code {"engine":"springai|plain|sdk"}}: changes it for the whole running app. Not saved: a restart returns to
 *       {@code app.llm.engine} (env {@code LLM_ENGINE}). An unknown name is a 400.</li>
 *   <li><b>Why dynamic</b>: to compare engines on the same page and watch the API journal label each call with the engine that served it.</li>
 * </ul>
 */
@RestController
public class EngineController {
    private static final Map<String, String> DESCRIPTION = Map.of(
            "springai", "Spring AI: ChatClient, PromptTemplate and structured-output converters",
            "plain", "plain Java: the JDK HttpClient speaks to Anthropic directly (00-plain-llm)",
            "sdk", "official Java SDKs: Anthropic's for Claude calls, OpenAI's for OpenAI calls, typed clients with their own retries (00-sdk-llm)");

    private final EngineSwitch engines;

    public EngineController(EngineSwitch engines) {
        this.engines = engines;
    }

    @GetMapping({"/lab/engine", "/engine"})
    public Map<String, Object> engine() {
        return view();
    }

    @PostMapping({"/lab/engine", "/engine"})
    public Map<String, Object> select(@RequestBody Map<String, String> body) {
        engines.select(body == null ? null : body.get("engine"));
        return view();
    }

    private Map<String, Object> view() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("engine", engines.current());
        m.put("available", engines.available());
        m.put("description", DESCRIPTION.get(engines.current()));
        return m;
    }
}
