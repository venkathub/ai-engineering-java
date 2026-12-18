package com.aiengineering.observability;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.search.Search;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Chat with metering: tokens, cost and budget.
 *
 * <ul>
 *   <li><b>What</b>: every call records tokens (Micrometer), estimates cost, charges a tenant budget.</li>
 *   <li><b>Why</b>: you cannot control what you cannot see; budgets stop runaway spend.</li>
 *   <li><b>Which</b>: price comes from the request (playground) or from {@code app.pricing.models}; if neither is set, cost is reported as null - never guessed.</li>
 *   <li><b>How</b>: BudgetGuard.allow -> LLM call -> TokenUsageRecorder -> CostCalculator -> BudgetGuard.charge.</li>
 * </ul>
 */
@RestController
public class TrackedChatController {
    private static final Logger log = LoggerFactory.getLogger(TrackedChatController.class);


    public record ChatRequest(String q, String tenant, BigDecimal inputPricePerM, BigDecimal outputPricePerM) {}

    private final ChatClient chatClient;
    private final TokenUsageRecorder recorder;
    private final CostCalculator calculator;
    private final BudgetGuard budget;
    private final MeterRegistry registry;

    public TrackedChatController(ChatClient.Builder builder, TokenUsageRecorder recorder, CostCalculator calculator,
                                 BudgetGuard budget, MeterRegistry registry) {
        this.chatClient = builder.build();
        this.recorder = recorder;
        this.calculator = calculator;
        this.budget = budget;
        this.registry = registry;
    }

    @PostMapping("/chat")
    public ResponseEntity<Map<String, Object>> chat(@RequestBody ChatRequest r) {
        String tenant = r.tenant() == null ? "default" : r.tenant();
        if (!budget.allow(tenant)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("error", "daily budget exceeded for " + tenant));
        }
        log.debug("budget check passed for tenant={}; calling the LLM", tenant);
        ChatResponse resp = chatClient.prompt().user(r.q()).call().chatResponse();
        long in = resp.getMetadata().getUsage().getPromptTokens(), out = resp.getMetadata().getUsage().getCompletionTokens();
        String model = resp.getMetadata().getModel();
        log.debug("usage: model={} inputTokens={} outputTokens={} (recorded as Micrometer counters ai.tokens.*)", model, in, out);
        recorder.record(model, "playground", in, out);

        BigDecimal cost = null;
        try {
            cost = (r.inputPricePerM() != null && r.outputPricePerM() != null)
                    ? CostCalculator.costUsd(r.inputPricePerM(), r.outputPricePerM(), in, out)
                    : calculator.costUsd(model, in, out);
            budget.charge(tenant, cost);
        } catch (IllegalArgumentException noPrice) { /* no price configured: leave cost null */ }

        log.debug("cost estimate: {} USD (null = no price known); tenant {} charged", cost, tenant);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("answer", resp.getResult().getOutput().getText());
        body.put("model", model);
        body.put("inputTokens", in);
        body.put("outputTokens", out);
        body.put("costUsd", cost);
        body.put("note", cost == null ? "No price known: enter prices (USD per 1M tokens) to see cost." : "cost uses the prices you supplied/configured");
        return ResponseEntity.ok(body);
    }

    @GetMapping("/usage")
    public Map<String, Object> usage() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("inputTokens", Search.in(registry).name("ai.tokens.input").counters().stream().mapToDouble(c -> c.count()).sum());
        m.put("outputTokens", Search.in(registry).name("ai.tokens.output").counters().stream().mapToDouble(c -> c.count()).sum());
        return m;
    }

    @GetMapping("/budget/{tenant}")
    public Map<String, Object> budget(@PathVariable String tenant) {
        return Map.of("tenant", tenant, "spentUsd", budget.spent(tenant), "limitUsd", budget.limit(), "allowed", budget.allow(tenant));
    }

    /** Simulates spend so you can see the 429 without burning money. */
    @PostMapping("/budget/{tenant}/charge")
    public Map<String, Object> charge(@PathVariable String tenant, @RequestParam BigDecimal usd) {
        budget.charge(tenant, usd);
        return budget(tenant);
    }
}
