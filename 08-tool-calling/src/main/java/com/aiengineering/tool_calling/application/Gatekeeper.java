package com.aiengineering.tool_calling.application;

import com.aiengineering.tool_calling.domain.model.Approval;
import com.aiengineering.tool_calling.domain.model.CallRecord;
import com.aiengineering.tool_calling.domain.model.Decision;
import com.aiengineering.tool_calling.domain.model.Outcome;
import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.ToolFailure;
import com.aiengineering.tool_calling.domain.model.ToolKind;
import com.aiengineering.tool_calling.domain.model.ToolOutput;
import com.aiengineering.tool_calling.domain.model.ToolRequest;
import com.aiengineering.tool_calling.domain.model.Verdict;
import com.aiengineering.tool_calling.domain.rule.Arguments;
import com.aiengineering.tool_calling.domain.rule.Catalogue;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The one door every tool request goes through: the hand-written loop, Spring AI's loop and a call made by hand all end up here.
 * <pre>
 *   known tool?    the name must be one of the tools offered in this request   no -> INVALID
 *   arguments ok?  (ArgumentCheck)  against the tool's precise schema           no -> INVALID
 *   allowed?       (ToolPolicy)     ALLOW / NEEDS_APPROVAL / DENY               DENY -> REFUSED, NEEDS_APPROVAL -> QUEUED
 *   run            (ToolRunner)     the tool's own checks apply inside          EXECUTED or FAILED
 *   record         (AuditTrail)     always, whatever happened
 * </pre>
 * <ul>
 *   <li><b>The order matters</b>: nothing is asked of the policy before the arguments are known to be well-formed, and nothing
 *       runs before the policy has spoken.</li>
 *   <li><b>Every outcome becomes text for the model</b>, including "refused" and "waiting for approval". The model then tells the
 *       customer the truth, because the result is all it knows.</li>
 *   <li><b>A write is decided and run as one step</b>, one write at a time. A read is not held up by that, so a slow carrier does
 *       not block a refund.</li>
 *   <li><b>"Offered" is checked, not assumed</b>: a model can ask for a tool it was not given in this request (it may remember the
 *       name from an earlier turn or invent one). That request is not run.</li>
 * </ul>
 */
@Component
public class Gatekeeper {
    private final ArgumentCheck check;
    private final ToolPolicy policy;
    private final ToolRunner runner;
    private final ApprovalQueue approvals;
    private final AuditTrail audit;
    private static final Logger LOG = LoggerFactory.getLogger(Gatekeeper.class);
    private final Object writes = new Object();

    public Gatekeeper(ArgumentCheck check, ToolPolicy policy, ToolRunner runner, ApprovalQueue approvals, AuditTrail audit) {
        this.check = check;
        this.policy = policy;
        this.runner = runner;
        this.approvals = approvals;
        this.audit = audit;
    }

    public CallRecord handle(String customer, String via, int round, ToolRequest request, List<ToolDef> offered) {
        long start = System.nanoTime();
        CallRecord record = decide(customer, round, request, offered, start);
        audit.record(customer, via, request.name(), request.arguments(), record.decision() == null ? "-" : record.decision().name(), record.outcome().name(),
                record.outcome() == Outcome.EXECUTED ? "" : record.result());
        return record;
    }

    private CallRecord decide(String customer, int round, ToolRequest request, List<ToolDef> offered, long start) {
        boolean onOffer = offered.stream().anyMatch(t -> t.name().equals(request.name()));
        ToolDef tool = onOffer ? Catalogue.find(request.name()).orElse(null) : null;
        if (tool == null) {
            String names = offered.isEmpty() ? "none" : String.join(", ", offered.stream().map(ToolDef::name).toList());
            return record(round, request, "unknown tool", null, null, Outcome.INVALID, "The call was not run: there is no tool named " + shown(request.name()) + " here. The tools are: " + names + ".", true, start, null);
        }
        String problem;
        try {
            problem = check.problem(tool, request.arguments());
        } catch (RuntimeException broken) {
            // A check that cannot finish is a "no": the call is not run, and it still gets its line in the audit trail.
            LOG.warn("The argument check failed for tool {}: {}", tool.name(), broken.toString());
            problem = "The arguments could not be checked.";
        }
        if (problem != null) return record(round, request, problem, null, null, Outcome.INVALID, "The call was not run: " + problem, true, start, null);

        JsonNode arguments = Arguments.parse(request.arguments());
        if (tool.kind() == ToolKind.WRITE) {
            // One write at a time from "may it run?" to "it ran": the policy reads what the order has been refunded so far, and a
            // second refund deciding on the same old number would slip under the limit.
            synchronized (writes) {
                return decideAndRun(customer, round, request, tool, arguments, start);
            }
        }
        return decideAndRun(customer, round, request, tool, arguments, start);
    }

    private CallRecord decideAndRun(String customer, int round, ToolRequest request, ToolDef tool, JsonNode arguments, long start) {
        Verdict verdict = policy.decide(customer, tool, arguments);
        if (verdict.decision() == Decision.DENY) {
            return record(round, request, null, verdict.decision(), verdict.reason(), Outcome.REFUSED, "Refused by the shop's rules: " + verdict.reason() + " Nothing was changed.", true, start, null);
        }
        if (verdict.decision() == Decision.NEEDS_APPROVAL) {
            try {
                Approval waiting = approvals.request(customer, tool.name(), request.arguments(), verdict.reason());
                return record(round, request, null, verdict.decision(), verdict.reason(), Outcome.QUEUED,
                        "Not done yet. " + verdict.reason() + " It is waiting as request " + waiting.id() + ". Tell the customer that it waits for approval and is not done.", false, start, waiting.id());
            } catch (ToolFailure full) {
                return record(round, request, null, verdict.decision(), verdict.reason(), Outcome.REFUSED, full.getMessage(), true, start, null);
            }
        }
        ToolOutput output = runner.run(customer, tool.name(), arguments);
        return record(round, request, null, verdict.decision(), verdict.reason(), output.error() ? Outcome.FAILED : Outcome.EXECUTED, output.content(), output.error(), start, null);
    }

    /**
     * Runs {@code work} while no other write is being decided or run. An approval uses it, so an approved refund and a refund the
     * model asks for at the same moment cannot both read the same "refunded so far". The caller takes this lock before the approval
     * queue's own, the same order as a write that gets queued, so the two can never wait for each other.
     */
    public <T> T oneWriteAtATime(Supplier<T> work) {
        synchronized (writes) {
            return work.get();
        }
    }

    /** A request over the call limit: not run, told to the model, and written to the audit trail like every other request. */
    public CallRecord skipped(String customer, String via, int round, ToolRequest request, int limit) {
        String said = "Not run: this question already made " + limit + " tool calls, which is the limit. Answer with what you have.";
        audit.record(customer, via, request.name(), request.arguments(), "-", Outcome.SKIPPED.name(), said);
        return new CallRecord(round, request.id(), request.name(), request.arguments(), null, null, null, Outcome.SKIPPED, said, true, 0, null);
    }

    /** Runs a call a person has approved. The policy is not asked again: the approval is its answer. The tool's own checks still apply. */
    public ToolOutput runApproved(Approval approval) {
        ToolOutput output = runner.run(approval.customer(), approval.tool(), Arguments.parse(approval.arguments()));
        audit.record(approval.customer(), "approval " + approval.id(), approval.tool(), approval.arguments(), "APPROVED", output.error() ? Outcome.FAILED.name() : Outcome.EXECUTED.name(),
                output.error() ? output.content() : "");
        return output;
    }

    public void rejected(Approval approval) {
        audit.record(approval.customer(), "approval " + approval.id(), approval.tool(), approval.arguments(), "REJECTED", "-", "");
    }

    private static CallRecord record(int round, ToolRequest request, String problem, Decision decision, String reason, Outcome outcome, String result, boolean error, long start, String approvalId) {
        return new CallRecord(round, request.id(), request.name(), request.arguments(), problem, decision, reason, outcome, result, error, (System.nanoTime() - start) / 1_000_000, approvalId);
    }

    private static String shown(String name) {
        String clean = name == null ? "" : name.replaceAll("[^A-Za-z0-9_.-]", "?");
        return clean.length() > 40 ? clean.substring(0, 40) : clean;
    }
}
