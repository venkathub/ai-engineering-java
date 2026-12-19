package com.aiengineering.structured_output.domain.rule;

import com.aiengineering.structured_output.domain.model.ActionItem;

import java.util.ArrayList;
import java.util.List;

/** Rules for a list result. An empty list is valid: notes may contain no action items. Owner and due may be null. */
public final class ActionRules {
    public static final int MAX_ITEMS = 50;

    private ActionRules() {}

    public static List<String> violations(List<ActionItem> items) {
        List<String> v = new ArrayList<>();
        if (items == null) return List.of("nothing was extracted");
        if (items.size() > MAX_ITEMS) v.add("at most " + MAX_ITEMS + " action items are accepted");
        for (int i = 0; i < items.size(); i++) {
            ActionItem a = items.get(i);
            if (a == null || a.task() == null || a.task().isBlank()) v.add("item " + (i + 1) + ": task is missing");
        }
        return v;
    }
}
