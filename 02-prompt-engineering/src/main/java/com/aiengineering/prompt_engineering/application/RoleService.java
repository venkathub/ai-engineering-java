package com.aiengineering.prompt_engineering.application;

import com.aiengineering.prompt_engineering.domain.model.RoleResult;
import com.aiengineering.prompt_engineering.domain.model.SummaryResult;
import com.aiengineering.prompt_engineering.domain.rule.Inputs;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Role prompting: "You are a {role}." changes vocabulary, depth and tone while the task stays the same.
 * WHY a use case of its own: the best way to learn what a role does is to see several answers to the SAME text side by side.
 * Costs one model call per role.
 */
@Service
public class RoleService {
    private final PromptService prompts;

    public RoleService(PromptService prompts) {
        this.prompts = prompts;
    }

    public List<RoleResult> compare(String text, List<String> roles, Integer maxWords) {
        Inputs.text(text, Inputs.TEXT_MAX);
        List<RoleResult> out = new ArrayList<>();
        for (String role : Inputs.roles(roles)) {
            SummaryResult r = prompts.summarize(text, role, maxWords, null, null);
            out.add(new RoleResult(role, r.answer(), r.usage()));
        }
        return out;
    }
}
