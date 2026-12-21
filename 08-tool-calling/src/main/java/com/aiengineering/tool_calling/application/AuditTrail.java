package com.aiengineering.tool_calling.application;

import com.aiengineering.tool_calling.domain.model.AuditEntry;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Every tool request, with what was decided and what happened.
 * <ul>
 *   <li><b>Why</b>: the answer shown to the customer is the model's summary. The trail is what the system did, written by code.
 *       When the two disagree, the trail is right.</li>
 *   <li><b>What is recorded</b>: refused, invalid and queued requests too, not only the ones that ran. Those are the ones a
 *       reviewer wants to see.</li>
 *   <li><b>Kept in memory, the newest {@code app.tools.audit-size}</b>. A real trail is appended to storage that cannot be edited.</li>
 * </ul>
 */
@Component
public class AuditTrail {
    public static final int ARGUMENTS_SHOWN = 300;
    private final Deque<AuditEntry> entries = new ArrayDeque<>();
    private final int size;
    private final Clock clock;
    private long counter;

    @Autowired
    public AuditTrail(ToolDefaults defaults) {
        this(defaults.auditSize(), Clock.systemUTC());
    }

    public AuditTrail(int size, Clock clock) {
        this.size = size;
        this.clock = clock;
    }

    public synchronized void record(String customer, String via, String tool, String arguments, String decision, String outcome, String detail) {
        String shown = arguments == null ? "" : arguments.length() > ARGUMENTS_SHOWN ? arguments.substring(0, ARGUMENTS_SHOWN) + "..." : arguments;
        entries.addFirst(new AuditEntry(++counter, Instant.now(clock).truncatedTo(ChronoUnit.SECONDS).toString(), customer, via, tool, shown, decision, outcome, detail));
        while (entries.size() > size) entries.removeLast();
    }

    /** Newest first. */
    public synchronized List<AuditEntry> entries() {
        return new ArrayList<>(entries);
    }

    public synchronized void reset() {
        entries.clear();
        counter = 0;
    }
}
