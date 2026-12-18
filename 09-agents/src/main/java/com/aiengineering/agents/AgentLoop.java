package com.aiengineering.agents;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A minimal agent: plan -> act -> observe -> repeat.
 *
 * <ul>
 *   <li><b>What</b>: the control loop around the LLM and its tools. Each turn the model returns a JSON decision: use a tool, or give the final answer.</li>
 *   <li><b>Why</b>: shows that an "agent" is just a loop with a stop condition - no magic.</li>
 *   <li><b>When</b>: tasks whose steps cannot be known in advance.</li>
 *   <li><b>Where</b>: orchestrator service. Tools are plain Java functions registered in {@code TOOLS}.</li>
 *   <li><b>Who</b>: runs for a specific user; every step is returned for audit.</li>
 *   <li><b>Which</b>: ALWAYS enforce max steps and a timeout ({@link AgentBudget}). Tools here are read-only/safe.</li>
 *   <li><b>How</b>: scratchpad of observations -> model decision -> run tool -> append -> repeat. TODO(learner): enforce the token budget using response usage.</li>
 * </ul>
 */
@Service
public class AgentLoop {
    private static final Logger log = LoggerFactory.getLogger(AgentLoop.class);


    public record Decision(String action, String tool, String input, String answer) {}
    public record Step(int n, String tool, String input, String observation) {}
    public record Result(String answer, List<Step> steps, String stoppedBecause) {}

    private static final Map<String, Function<String, String>> TOOLS = Map.of(
            "calculator", AgentLoop::calculate,
            "wordCount", in -> String.valueOf(in.trim().isEmpty() ? 0 : in.trim().split("\\s+").length),
            "orderStatus", in -> in.trim().equals("ORD-1001") ? "SHIPPED" : "NOT_FOUND");

    private final ChatClient chatClient;

    public AgentLoop(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    public Result run(String goal, AgentBudget budget) {
        Instant deadline = Instant.now().plus(budget.timeout());
        List<Step> steps = new ArrayList<>();
        for (int n = 1; n <= budget.maxSteps(); n++) {
            if (Instant.now().isAfter(deadline)) return new Result(null, steps, "timeout");
            log.debug("agent step {}/{}: asking the model what to do next ({} observation(s) so far)", n, budget.maxSteps(), steps.size());
            Decision d = chatClient.prompt().user(prompt(goal, steps)).call().entity(Decision.class);
            log.debug("agent step {} decision: action={} tool={} input=\"{}\"", n, d.action(), d.tool(), d.input());
            if ("final".equalsIgnoreCase(d.action())) return new Result(d.answer(), steps, "goal reached");
            var tool = TOOLS.get(d.tool());
            String obs = tool == null ? "ERROR: unknown tool " + d.tool() : safe(tool, d.input());
            log.debug("agent step {} observation from {}: {}", n, d.tool(), obs);
            steps.add(new Step(n, d.tool(), d.input(), obs));
        }
        log.debug("agent stopped: max steps ({}) reached without a final answer - the budget did its job", budget.maxSteps());
        return new Result(null, steps, "max steps reached");
    }

    private static String safe(Function<String, String> tool, String input) {
        try { return tool.apply(input == null ? "" : input); } catch (RuntimeException e) { return "ERROR: " + e.getMessage(); }
    }

    private static String prompt(String goal, List<Step> steps) {
        StringBuilder sb = new StringBuilder("""
                You are an agent. Goal: %s
                Tools: calculator(input like "12 * 7"), wordCount(input text), orderStatus(input like "ORD-1001").
                Respond with JSON only: {"action":"tool"|"final","tool":"<name or empty>","input":"<tool input or empty>","answer":"<final answer or empty>"}.
                Use a tool when you need data; use action "final" once you can answer.
                Observations so far:
                """.formatted(goal));
        if (steps.isEmpty()) sb.append("(none)\n");
        for (Step s : steps) sb.append(s.n()).append(". ").append(s.tool()).append("(").append(s.input()).append(") -> ").append(s.observation()).append("\n");
        return sb.toString();
    }

    /** Tiny safe calculator: "a op b" with + - * / only. No eval() of model-provided code! */
    static String calculate(String expr) {
        var m = java.util.regex.Pattern.compile("^\\s*(-?\\d+(?:\\.\\d+)?)\\s*([+\\-*/])\\s*(-?\\d+(?:\\.\\d+)?)\\s*$").matcher(expr);
        if (!m.matches()) return "ERROR: use the form 'a op b'";
        double a = Double.parseDouble(m.group(1)), b = Double.parseDouble(m.group(3));
        return String.valueOf(switch (m.group(2)) { case "+" -> a + b; case "-" -> a - b; case "*" -> a * b; default -> b == 0 ? Double.NaN : a / b; });
    }
}
