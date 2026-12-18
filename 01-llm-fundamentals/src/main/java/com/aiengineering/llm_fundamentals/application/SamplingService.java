package com.aiengineering.llm_fundamentals.application;

import com.aiengineering.llm_fundamentals.domain.model.ChatRequest;
import com.aiengineering.llm_fundamentals.domain.model.Completion;
import com.aiengineering.llm_fundamentals.domain.model.Msg;
import com.aiengineering.llm_fundamentals.domain.model.ProbeResult;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.domain.port.LlmChat;
import com.aiengineering.llm_fundamentals.domain.port.ModelCatalog;
import com.aiengineering.llm_fundamentals.domain.port.SamplingGateway;
import com.aiengineering.llm_fundamentals.domain.rule.Inputs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Temperature and top-p: what a model accepts and what they do.
 *
 * <ul>
 *   <li><b>Why</b>: sampling settings trade determinism for variety, but support differs by model and by client library:
 *       Claude Sonnet 5 and newer refuse them, older Claude models accept temperature OR top-p, OpenAI accepts both, and
 *       Spring AI 2.1.1 drops them for every Claude model. So there are four paths here.</li>
 *   <li><b>How</b>: {@link #probe} asks the provider; {@link #claude} applies the settings through the {@link SamplingGateway}
 *       (direct HTTP, no ChatClient trace); {@link #openAi} uses the registered OpenAI provider; {@link #springAiDemo}
 *       sends them through Spring AI to show they are dropped.</li>
 * </ul>
 */
@Service
public class SamplingService {
    private static final Logger log = LoggerFactory.getLogger(SamplingService.class);
    private static final int CLAUDE_MAX_TEMPERATURE = 1, OPENAI_MAX_TEMPERATURE = 2, SAMPLE_MAX_TOKENS = 300;

    private final LlmChat llm;
    private final SamplingGateway gateway;
    private final ModelCatalog catalog;
    private final ProviderRegistry providers;

    public SamplingService(LlmChat llm, SamplingGateway gateway, ModelCatalog catalog, ProviderRegistry providers) {
        this.llm = llm;
        this.gateway = gateway;
        this.catalog = catalog;
        this.providers = providers;
    }

    /** Same prompt at temperature 0.0 and 1.0 through Spring AI. On current Claude models both are identical requests (settings are dropped). */
    public Map<String, String> springAiDemo(String prompt) {
        Inputs.question(prompt, Inputs.QUESTION_CHAT);
        Map<String, String> out = new LinkedHashMap<>();
        for (double t : new double[]{0.0, 1.0}) {
            log.debug("sampling demo: calling through Spring AI with temperature={}", t);
            out.put("temperature=" + t, llm.complete(new ChatRequest(null, List.of(new Msg("user", prompt)), null, t)).answer());
        }
        return out;
    }

    public List<ProbeResult> probe(String model) {
        return gateway.probe(modelOrDefault(model));
    }

    public Completion claude(String prompt, String model, Double temperature, Double topP) {
        Inputs.question(prompt, Inputs.QUESTION_LAB);
        Inputs.temperature(temperature, CLAUDE_MAX_TEMPERATURE);
        Inputs.topP(topP);
        return gateway.sample(modelOrDefault(model), prompt, temperature, topP, SAMPLE_MAX_TOKENS);
    }

    public Completion openAi(String prompt, double temperature, Double topP) {
        Inputs.question(prompt, Inputs.QUESTION_LAB);
        Inputs.temperature(temperature, OPENAI_MAX_TEMPERATURE);
        Inputs.topP(topP);
        ChatProvider p = providers.get("openai");
        long t0 = System.nanoTime();
        var o = p.call(prompt, temperature, topP);
        return new Completion(p.model(), temperature, topP, o.answer(), o.inputTokens(), o.outputTokens(), o.finishReason(), (System.nanoTime() - t0) / 1_000_000);
    }

    private String modelOrDefault(String model) {
        String m = Inputs.modelId(model);
        return m == null ? catalog.configuredModel() : m;
    }
}
