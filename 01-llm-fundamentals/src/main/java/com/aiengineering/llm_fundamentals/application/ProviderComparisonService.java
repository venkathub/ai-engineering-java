package com.aiengineering.llm_fundamentals.application;

import com.aiengineering.llm.chat.StreamChunk;
import reactor.core.publisher.Flux;
import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.model.ProviderResult;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.domain.rule.Inputs;
import com.aiengineering.labguards.Redact;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * The same question to every registered provider, side by side.
 *
 * <ul>
 *   <li><b>Why</b>: "provider differences": same code shape, different answers, token counts and latency.</li>
 *   <li><b>How</b>: providers run one after the other on the request thread (so they share one trace). A provider that
 *       fails is reported in its own result and never stops the others.</li>
 * </ul>
 */
@Service
public class ProviderComparisonService {
    private static final Logger log = LoggerFactory.getLogger(ProviderComparisonService.class);

    private final ProviderRegistry registry;

    public ProviderComparisonService(ProviderRegistry registry) {
        this.registry = registry;
    }

    public List<ProviderResult> compare(String prompt) {
        Inputs.question(prompt, Inputs.QUESTION_LAB);
        List<ProviderResult> out = new ArrayList<>();
        for (ChatProvider p : registry.all()) out.add(timed(p, prompt));
        return out;
    }

    /** One provider, streamed. The provider id comes from the registry, so an unknown id is a clear error and not a guess. */
    public Flux<StreamChunk> stream(String providerId, String prompt) {
        Inputs.question(prompt, Inputs.QUESTION_LAB);
        log.debug("stream: provider {} (streamed)", providerId);
        return registry.get(providerId).stream(prompt);
    }

    private ProviderResult timed(ChatProvider p, String prompt) {
        long t0 = System.nanoTime();
        try {
            ChatOutcome o = p.call(prompt);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            log.debug("compare: {} answered in {} ms, in={} out={}", p.displayName(), ms, o.inputTokens(), o.outputTokens());
            return new ProviderResult(p.displayName(), p.model(), true, o.answer(), o.inputTokens(), o.outputTokens(), ms, null, p.modelNotice());
        } catch (RuntimeException e) {
            long ms = (System.nanoTime() - t0) / 1_000_000;
            log.debug("compare: {} failed after {} ms: {}", p.displayName(), ms, Redact.message(e));
            return new ProviderResult(p.displayName(), p.model(), false, null, null, null, ms, Redact.message(e), p.modelSuggestion());
        }
    }
}
