package com.aiengineering.structured_output.application;

import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.Outcome;
import com.aiengineering.structured_output.domain.port.StructuredLlm;
import com.aiengineering.structured_output.domain.rule.ActionRules;
import com.aiengineering.structured_output.domain.rule.Inputs;
import org.springframework.stereotype.Service;

import java.util.List;

/** List output: zero or more items from one text. An empty list is a valid answer when the notes contain no action items. */
@Service
public class ActionItemService {
    static final String SYSTEM = "Extract every action item from the meeting notes. An action item is a task someone must do. "
            + "owner and due are null when the notes do not say. Return an empty list when there are no action items.";

    private final StructuredLlm llm;
    private final ValidatingExtractor loop;

    public ActionItemService(StructuredLlm llm, ValidatingExtractor loop) {
        this.llm = llm;
        this.loop = loop;
    }

    public Outcome<List<ActionItem>> extract(String notes, boolean retry) {
        String clean = Inputs.text(notes);
        return loop.run(clean, retry, msg -> llm.many(SYSTEM, msg, ActionItem.class), ActionRules::violations);
    }
}
