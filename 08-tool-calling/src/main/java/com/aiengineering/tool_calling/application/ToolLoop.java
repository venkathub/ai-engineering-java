package com.aiengineering.tool_calling.application;

import com.aiengineering.tool_calling.domain.model.CallRecord;
import com.aiengineering.tool_calling.domain.model.Choice;
import com.aiengineering.tool_calling.domain.model.ModelReply;
import com.aiengineering.tool_calling.domain.model.ModelStep;
import com.aiengineering.tool_calling.domain.model.Outcome;
import com.aiengineering.tool_calling.domain.model.ToolAnswer;
import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.ToolRequest;
import com.aiengineering.tool_calling.domain.model.ToolRun;
import com.aiengineering.tool_calling.domain.model.Turn;
import com.aiengineering.tool_calling.domain.rule.Prompts;
import com.aiengineering.tool_calling.domain.rule.TokenEstimate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * The tool loop, written out.
 * <pre>
 *   turns = [ the question ]
 *   repeat, at most maxRounds times:
 *     reply = ModelTurn.ask(turns, tools)              one model call
 *     no tool requests in the reply?  -> that text is the answer, stop
 *     for each request:  Gatekeeper.handle(request)    check, policy, run or queue, audit
 *     turns += what the model said, then one result per request
 * </pre>
 * <ul>
 *   <li><b>The model decides when it is done</b>: it stops asking for tools and writes text. The application decides when the model
 *       has had enough: {@code maxRounds} model calls and {@code maxToolCalls} tool requests per question. Without those limits a
 *       model that keeps asking would run, and cost, without end.</li>
 *   <li><b>Every request gets a result, even one that was not run.</b> The provider refuses a conversation in which a tool request
 *       has no result, and the model needs to know what happened.</li>
 *   <li><b>Several requests in one reply</b> are handled in the order given, one after another. They could run at the same time
 *       when all are reads.</li>
 *   <li><b>A forced choice applies to the first model call only.</b> "Must call a tool" on every round would never let the model
 *       answer; after the first round the choice is auto.</li>
 *   <li><b>Not every model accepts a forced choice.</b> Claude Sonnet 5.5 and Claude Opus 5.5 accept only auto and none; with any or
 *       tool the provider answers with an error and no model runs. The loop passes the choice on and does not hide that error.</li>
 *   <li><b>Cost grows with every round</b>: each model call sends the tool definitions and the whole conversation again. Three
 *       rounds are not three times the first call; they are more.</li>
 *   <li><b>The prompt fits the request</b>: when no tool can be called, the model is told so instead of being told to use tools.</li>
 *   <li><b>A reply with neither text nor a tool request</b> ends the loop as {@code no-text}. It is rare, and it is not an answer.</li>
 *   <li><b>Results are fenced as data</b> ({@link Prompts#fence}) before they go to the model.</li>
 * </ul>
 */
@Component
public class ToolLoop {
    private final ModelTurn model;
    private final Gatekeeper gate;
    private final ToolDefaults defaults;

    public ToolLoop(ModelTurn model, Gatekeeper gate, ToolDefaults defaults) {
        this.model = model;
        this.gate = gate;
        this.defaults = defaults;
    }

    public ToolRun run(String customer, String question, List<ToolDef> offered, Choice choice, boolean parallel, int maxRounds) {
        long start = System.nanoTime();
        List<Turn> turns = new ArrayList<>(List.of(new Turn.User(question)));
        List<ModelStep> steps = new ArrayList<>();
        List<CallRecord> calls = new ArrayList<>();
        long in = 0;
        long out = 0;
        String answer = null;
        String stopped = "round-limit";
        Choice current = choice;
        String system = Prompts.system(!offered.isEmpty() && !"none".equals(choice.mode()));

        for (int round = 1; round <= maxRounds; round++) {
            long began = System.nanoTime();
            ModelReply reply = model.ask(system, turns, offered, current, defaults.maxAnswerTokens(), parallel);
            steps.add(new ModelStep(round, reply.text(), reply.calls().size(), reply.inputTokens(), reply.outputTokens(), reply.stopReason(), (System.nanoTime() - began) / 1_000_000));
            in += reply.inputTokens();
            out += reply.outputTokens();
            if (reply.calls().isEmpty()) {
                answer = reply.text();
                boolean ended = "end_turn".equals(reply.stopReason()) || reply.stopReason() == null || reply.stopReason().isBlank();
                stopped = !ended ? reply.stopReason() : answer == null || answer.isBlank() ? "no-text" : "answered";
                break;
            }
            List<ToolAnswer> answers = new ArrayList<>();
            for (ToolRequest request : reply.calls()) {
                CallRecord record = calls.size() >= defaults.maxToolCalls()
                        ? skipped(round, request)
                        : gate.handle(customer, "loop", round, request, offered);
                calls.add(record);
                answers.add(new ToolAnswer(request.id(), request.name(), Prompts.fence(request.name(), record.result()), record.error()));
            }
            turns.add(new Turn.Assistant(reply.text(), reply.calls()));
            turns.add(new Turn.Results(answers));
            current = Choice.AUTO;
        }
        if (answer == null) {
            answer = "Stopped after " + maxRounds + " model call(s) without a final answer. What was done is listed in the tool calls.";
        }
        int executed = (int) calls.stream().filter(c -> c.outcome() == Outcome.EXECUTED).count();
        return new ToolRun(customer, question, answer, stopped, steps.size(), steps.size(), calls.size(), executed, in, out, (System.nanoTime() - start) / 1_000_000,
                model.engine(), offered.stream().map(ToolDef::name).toList(), definitionTokens(offered), steps, calls, system);
    }

    private CallRecord skipped(int round, ToolRequest request) {
        return new CallRecord(round, request.id(), request.name(), request.arguments(), null, null, null, Outcome.SKIPPED,
                "Not run: this question already made " + defaults.maxToolCalls() + " tool calls, which is the limit. Answer with what you have.", true, 0, null);
    }

    public static int definitionTokens(List<ToolDef> tools) {
        return tools.stream().mapToInt(t -> TokenEstimate.of(t.name()) + TokenEstimate.of(t.description()) + TokenEstimate.of(t.schema())).sum();
    }
}
