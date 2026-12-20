package com.aiengineering.tool_calling.application;

import com.aiengineering.tool_calling.domain.model.Approval;
import com.aiengineering.tool_calling.domain.model.ApprovalStatus;
import com.aiengineering.tool_calling.domain.model.ToolFailure;
import com.aiengineering.tool_calling.domain.model.ToolOutput;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Writes that wait for a person.
 * <ul>
 *   <li><b>The model can ask; only a person can approve.</b> There is no tool that approves. Approval is a separate HTTP call the
 *       model has no way to make.</li>
 *   <li><b>The exact call is stored</b>: tool, arguments and customer. Approving runs that call. The person approves what they see,
 *       and the model cannot change it afterwards.</li>
 *   <li><b>Exactly once</b>: deciding is synchronized and only a PENDING request can be decided, so two clicks do not cancel or
 *       refund twice.</li>
 *   <li><b>A request expires</b> after {@code app.tools.approval-minutes}. An approval given days later would act on a situation
 *       that has changed.</li>
 *   <li><b>The number waiting is limited</b>, so a model in a loop cannot fill the queue.</li>
 *   <li><b>In memory</b>: a restart loses the queue. A real one is a table, and the approver is a signed-in member of staff.</li>
 * </ul>
 */
@Component
public class ApprovalQueue {
    private final Map<String, Approval> all = new LinkedHashMap<>();
    private final int minutes;
    private final int maxPending;
    private final Clock clock;
    private int counter;

    @Autowired
    public ApprovalQueue(ToolDefaults defaults) {
        this(defaults.approvalMinutes(), defaults.maxPendingApprovals(), Clock.systemUTC());
    }

    public ApprovalQueue(int minutes, int maxPending, Clock clock) {
        this.minutes = minutes;
        this.maxPending = maxPending;
        this.clock = clock;
    }

    /** Stores the call. The same pending call of the same customer is not stored twice: the model sometimes asks again. */
    public synchronized Approval request(String customer, String tool, String arguments, String reason) {
        expire();
        for (Approval a : all.values()) {
            if (a.status() == ApprovalStatus.PENDING && a.customer().equals(customer) && a.tool().equals(tool) && a.arguments().equals(arguments)) return a;
        }
        if (all.values().stream().filter(a -> a.status() == ApprovalStatus.PENDING).count() >= maxPending) {
            throw new ToolFailure("Too many requests are already waiting for approval. This one was not added.");
        }
        Approval created = new Approval("A-" + (++counter), customer, tool, arguments, reason, ApprovalStatus.PENDING, now(), null, null);
        all.put(created.id(), created);
        return created;
    }

    /** Runs the stored call and records what it said. Refuses an id that is unknown or no longer pending. */
    public synchronized Approval approve(String id, Function<Approval, ToolOutput> run) {
        Approval pending = pending(id);
        ToolOutput output = run.apply(pending);
        Approval decided = pending.with(output.error() ? ApprovalStatus.FAILED : ApprovalStatus.APPROVED, now(), output.content());
        all.put(id, decided);
        return decided;
    }

    public synchronized Approval reject(String id) {
        Approval decided = pending(id).with(ApprovalStatus.REJECTED, now(), "Rejected by a person. Nothing was changed.");
        all.put(id, decided);
        return decided;
    }

    private Approval pending(String id) {
        expire();
        Approval found = all.get(id);
        if (found == null) throw new IllegalArgumentException("There is no approval request " + id + ".");
        if (found.status() != ApprovalStatus.PENDING) throw new IllegalArgumentException("Approval request " + id + " is " + found.status() + ", so it cannot be decided again.");
        return found;
    }

    /** Newest first; all customers when {@code customer} is null. */
    public synchronized List<Approval> list(String customer) {
        expire();
        List<Approval> out = new ArrayList<>();
        for (Approval a : all.values()) if (customer == null || a.customer().equals(customer)) out.add(0, a);
        return out;
    }

    private void expire() {
        Instant limit = Instant.now(clock).minus(Duration.ofMinutes(minutes));
        all.replaceAll((id, a) -> a.status() == ApprovalStatus.PENDING && Instant.parse(a.createdAt()).isBefore(limit)
                ? a.with(ApprovalStatus.EXPIRED, now(), "Nobody decided within " + minutes + " minutes. Nothing was changed.") : a);
    }

    private String now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.SECONDS).toString();
    }

    public synchronized void reset() {
        all.clear();
        counter = 0;
    }
}
