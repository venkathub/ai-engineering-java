package com.aiengineering.agents;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** POST /agent/run, /workflow/chain, /workflow/route, /workflow/parallel. Budget is clamped server-side. */
@RestController
public class AgentController {

    public record RunRequest(String goal, Integer maxSteps) {}
    public record TopicRequest(String topic) {}
    public record RouteRequest(String request) {}
    public record ParallelRequest(List<String> inputs) {}

    private final AgentLoop agent;
    private final WorkflowPatterns workflows;

    public AgentController(AgentLoop agent, WorkflowPatterns workflows) {
        this.agent = agent;
        this.workflows = workflows;
    }

    @PostMapping("/agent/run")
    public AgentLoop.Result run(@RequestBody RunRequest r) {
        int steps = Math.max(1, Math.min(r.maxSteps() == null ? 6 : r.maxSteps(), 10)); // callers may ask for less, never more
        return agent.run(r.goal(), new AgentBudget(steps, 4000, Duration.ofSeconds(60)));
    }

    @PostMapping("/workflow/chain")
    public List<String> chain(@RequestBody TopicRequest r) { return workflows.chain(r.topic()); }

    @PostMapping("/workflow/route")
    public Map<String, String> route(@RequestBody RouteRequest r) { return Map.of("answer", workflows.route(r.request())); }

    @PostMapping("/workflow/parallel")
    public List<String> parallel(@RequestBody ParallelRequest r) { return workflows.parallelize(r.inputs()); }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public String bad(IllegalArgumentException e) { return e.getMessage(); }
}
