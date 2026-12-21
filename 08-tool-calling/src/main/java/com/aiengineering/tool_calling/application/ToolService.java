package com.aiengineering.tool_calling.application;

import com.aiengineering.tool_calling.domain.model.Approval;
import com.aiengineering.tool_calling.domain.model.AuditEntry;
import com.aiengineering.tool_calling.domain.model.CallRecord;
import com.aiengineering.tool_calling.domain.model.Choice;
import com.aiengineering.tool_calling.domain.model.Customer;
import com.aiengineering.tool_calling.domain.model.DefinitionView;
import com.aiengineering.tool_calling.domain.model.DirectCall;
import com.aiengineering.tool_calling.domain.model.Experiment;
import com.aiengineering.tool_calling.domain.model.FrameworkRun;
import com.aiengineering.tool_calling.domain.model.Settings;
import com.aiengineering.tool_calling.domain.model.ShopView;
import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.ToolOutput;
import com.aiengineering.tool_calling.domain.model.ToolRequest;
import com.aiengineering.tool_calling.domain.model.ToolRun;
import com.aiengineering.tool_calling.domain.port.FrameworkTools;
import com.aiengineering.tool_calling.domain.port.Shop;
import com.aiengineering.tool_calling.domain.rule.Catalogue;
import com.aiengineering.tool_calling.domain.rule.Inputs;
import com.aiengineering.tool_calling.domain.rule.Prompts;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Service;

/**
 * The use cases behind the API. Each one checks its input first ({@link Inputs}), so nothing reaches a model or a tool unchecked.
 * <ul>
 *   <li><b>The customer is a request field in this lab.</b> A real service takes it from the signed-in user and never from the
 *       request body. Everything after this class treats the value as "who is asking" and enforces it.</li>
 * </ul>
 */
@Service
public class ToolService {
    private final ToolLoop loop;
    private final Gatekeeper gate;
    private final ApprovalQueue approvals;
    private final AuditTrail audit;
    private final DescriptionExperiment experiment;
    private final FrameworkTools framework;
    private final Shop shop;
    private final ModelTurn model;
    private final ToolDefaults defaults;
    private final AtomicBoolean experimentRunning = new AtomicBoolean();

    public ToolService(ToolLoop loop, Gatekeeper gate, ApprovalQueue approvals, AuditTrail audit, DescriptionExperiment experiment, FrameworkTools framework, Shop shop,
                       ModelTurn model, ToolDefaults defaults) {
        this.loop = loop;
        this.gate = gate;
        this.approvals = approvals;
        this.audit = audit;
        this.experiment = experiment;
        this.framework = framework;
        this.shop = shop;
        this.model = model;
        this.defaults = defaults;
    }

    /** The definitions as the model gets them. No model call. */
    public DefinitionView definitions(String descriptions) {
        String style = Inputs.descriptions(descriptions);
        List<ToolDef> tools = Catalogue.of(style);
        return new DefinitionView(style, tools, ToolLoop.definitionTokens(tools),
                "An estimate (about four characters per token). The definitions are sent with every model call of a request, not once.");
    }

    public List<ToolDef> derived() {
        return framework.derived();
    }

    /** The hand-written loop: one model call per round. */
    public ToolRun ask(String customer, String question, List<String> tools, String choice, String tool, Boolean parallel, Integer maxRounds, String descriptions) {
        String who = known(customer);
        String asked = Inputs.question(question);
        List<ToolDef> offered = Inputs.offered(tools, Catalogue.of(Inputs.descriptions(descriptions)));
        Choice how = Inputs.choice(choice, tool, offered);
        return loop.run(who, asked, offered, how, !Boolean.FALSE.equals(parallel), Inputs.rounds(maxRounds, defaults.maxRounds(), defaults.maxRounds()));
    }

    /** One tool request made by hand: the same door as a request from the model. No model call. */
    public DirectCall direct(String customer, String tool, String argumentsJson) {
        String who = known(customer);
        String name = Inputs.toolName(tool);
        CallRecord record = gate.handle(who, "direct", 0, new ToolRequest("direct", name, argumentsJson == null ? "{}" : argumentsJson), Catalogue.PRECISE);
        return new DirectCall(who, record);
    }

    /** Spring AI runs the loop; every tool request it makes still goes through this module's gate, and at most {@code max-tool-calls} of them are run. */
    public FrameworkRun askWithFramework(String customer, String question) {
        String who = known(customer);
        String asked = Inputs.question(question);
        List<CallRecord> calls = new ArrayList<>();
        long start = System.nanoTime();
        FrameworkTools.Reply reply = framework.ask(Prompts.SYSTEM, asked, defaults.maxAnswerTokens(), defaults.maxRounds(), (name, arguments) -> {
            // The framework decides how often it asks the model. The number of tool requests that are run is this module's to limit.
            if (calls.size() >= defaults.maxToolCalls()) {
                CallRecord skipped = gate.skipped(who, "springai", calls.size() + 1, new ToolRequest("springai-" + (calls.size() + 1), name, arguments), defaults.maxToolCalls());
                calls.add(skipped);
                return ToolOutput.failed(skipped.result());
            }
            CallRecord record = gate.handle(who, "springai", calls.size() + 1, new ToolRequest("springai-" + (calls.size() + 1), name, arguments), Catalogue.PRECISE);
            calls.add(record);
            return new ToolOutput(Prompts.fence(name, record.result()), record.error());
        });
        String said = reply.answer() == null ? "" : reply.answer().strip();
        String answer = said;
        if (reply.unfinished() || said.isEmpty()) {
            // Measured with a real model: it writes a sentence next to its next tool request. Shown alone, that sentence would look
            // like the answer. So the stop is said first, and the model's words are marked as what they are.
            answer = "Stopped without a final answer: the limit of " + defaults.maxRounds() + " model calls was reached. What was done is listed in the tool calls."
                    + (said.isEmpty() ? "" : " The model's last words, written before a tool request that was not run: " + said);
        }
        return new FrameworkRun(who, asked, answer, calls, reply.inputTokens(), reply.outputTokens(), (System.nanoTime() - start) / 1_000_000, framework.derived(),
                "Spring AI made the model calls through its own ChatClient, so they do not follow the engine switch, and it does not report how many there were.");
    }

    public List<Approval> approvals(String customer) {
        return approvals.list(customer == null || customer.isBlank() ? null : Inputs.customer(customer));
    }

    public Approval approve(String id) {
        String approval = Inputs.approvalId(id);
        return gate.oneWriteAtATime(() -> approvals.approve(approval, gate::runApproved));
    }

    public Approval reject(String id) {
        Approval rejected = approvals.reject(Inputs.approvalId(id));
        gate.rejected(rejected);
        return rejected;
    }

    public List<AuditEntry> audit() {
        return audit.entries();
    }

    public ShopView shop(String customer) {
        String who = known(customer);
        Customer found = shop.customer(who).orElseThrow();
        return new ShopView(found, shop.ordersOf(who), shop.products());
    }

    /** The sample data again, with an empty approval queue and audit trail, so a walk through the lab can be repeated. */
    public ShopView reset(String customer) {
        String who = known(customer == null || customer.isBlank() ? "C-1" : customer);   // checked first: a bad request must not wipe anything
        shop.reset();
        approvals.reset();
        audit.reset();
        return shop(who);
    }

    public Experiment experiment(String customer) {
        String who = known(customer);
        if (!experimentRunning.compareAndSet(false, true)) {
            throw new IllegalArgumentException("An experiment is already running. It makes 20 model calls; wait for it to finish.");
        }
        try {
            return experiment.run(who);
        } finally {
            experimentRunning.set(false);
        }
    }

    public Settings settings() {
        return new Settings(defaults.maxRounds(), defaults.maxToolCalls(), defaults.toolTimeoutMillis(), defaults.maxAnswerTokens(), defaults.refundAutoLimit(),
                defaults.refundApprovalLimit(), defaults.approvalMinutes(), defaults.maxPendingApprovals(), defaults.maxPendingPerCustomer(), defaults.auditSize(), model.engine());
    }

    private String known(String customer) {
        String id = Inputs.customer(customer);
        if (shop.customer(id).isEmpty()) throw new IllegalArgumentException("There is no customer " + id + ". The sample customers are C-1 and C-2.");
        return id;
    }
}
