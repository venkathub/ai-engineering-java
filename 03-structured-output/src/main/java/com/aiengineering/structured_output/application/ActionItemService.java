package com.aiengineering.structured_output.application;

import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.Outcome;
import com.aiengineering.structured_output.domain.model.StructuredMode;
import com.aiengineering.structured_output.domain.rule.ActionRules;
import com.aiengineering.structured_output.domain.rule.Inputs;
import org.springframework.stereotype.Service;

import java.util.List;

/** List output: zero or more items from one text. An empty list is a valid answer when the notes contain no action items. */
@Service
public class ActionItemService {
    static final String SYSTEM = "Extract every action item from the meeting notes. An action item is a task someone must do. "
            + "owner and due are null when the notes do not say. Return an empty list when there are no action items.";

    private final StructuredLlms llms;
    private final ValidatingExtractor loop;

    public ActionItemService(StructuredLlms llms, ValidatingExtractor loop) {
        this.llms = llms;
        this.loop = loop;
    }

    public Outcome<List<ActionItem>> extract(String notes, boolean retry) {
        return extract(notes, retry, StructuredMode.PROMPT);
    }

    public Outcome<List<ActionItem>> extract(String notes, boolean retry, StructuredMode mode) {
        String clean = Inputs.text(notes);
        var llm = llms.of(mode);
        return loop.run(clean, retry, msg -> llm.many(SYSTEM, msg, ActionItem.class), ActionRules::violations).inMode(mode);
    }
}
