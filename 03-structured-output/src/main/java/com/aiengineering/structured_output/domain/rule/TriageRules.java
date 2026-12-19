package com.aiengineering.structured_output.domain.rule;

import com.aiengineering.structured_output.domain.model.Triage;

import java.util.ArrayList;
import java.util.List;

/** Rules for a triage result. The enums are already guaranteed by parsing; the summary is free text and needs a check. */
public final class TriageRules {
    public static final int SUMMARY_MAX = 200;

    private TriageRules() {}

    public static List<String> violations(Triage t) {
        List<String> v = new ArrayList<>();
        if (t == null) return List.of("nothing was extracted");
        if (t.category() == null) v.add("category is missing");
        if (t.priority() == null) v.add("priority is missing");
        if (t.summary() == null || t.summary().isBlank()) v.add("summary is missing");
        else if (t.summary().length() > SUMMARY_MAX) v.add("summary must be at most " + SUMMARY_MAX + " characters");
        return v;
    }
}
