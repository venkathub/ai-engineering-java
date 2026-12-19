package com.aiengineering.prompt_engineering.api;

import com.aiengineering.prompt_engineering.application.DelimiterService;
import com.aiengineering.prompt_engineering.application.ReasoningService;
import com.aiengineering.prompt_engineering.application.RoleService;
import com.aiengineering.prompt_engineering.domain.model.DelimiterResult;
import com.aiengineering.prompt_engineering.domain.model.ReasoningResult;
import com.aiengineering.prompt_engineering.domain.model.RenderedPrompt;
import com.aiengineering.prompt_engineering.domain.model.RoleResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The remaining techniques, each as a side-by-side experiment:
 * <ul>
 *   <li>{@code POST /reason}: chain-of-thought on or off (1 call).</li>
 *   <li>{@code POST /roles}: the same text under several roles (1 call per role).</li>
 *   <li>{@code POST /delimiters/preview}: the fenced and unfenced prompts, FREE.</li>
 *   <li>{@code POST /delimiters}: both prompts sent to the model (2 calls).</li>
 * </ul>
 */
@RestController
public class TechniqueController {

    public record ReasonRequest(String question, Boolean stepByStep) {}   // optional flag: missing means direct mode
    public record RolesRequest(String text, List<String> roles, Integer maxWords) {}
    public record TextRequest(String text) {}

    private final ReasoningService reasoning;
    private final RoleService roles;
    private final DelimiterService delimiters;

    public TechniqueController(ReasoningService reasoning, RoleService roles, DelimiterService delimiters) {
        this.reasoning = reasoning;
        this.roles = roles;
        this.delimiters = delimiters;
    }

    @PostMapping("/reason")
    public ReasoningResult reason(@RequestBody ReasonRequest r) {
        return reasoning.solve(r.question(), Boolean.TRUE.equals(r.stepByStep()));
    }

    @PostMapping("/roles")
    public List<RoleResult> roles(@RequestBody RolesRequest r) {
        return roles.compare(r.text(), r.roles(), r.maxWords());
    }

    @PostMapping("/delimiters/preview")
    public List<RenderedPrompt> preview(@RequestBody TextRequest r) {
        return delimiters.preview(r.text());
    }

    @PostMapping("/delimiters")
    public List<DelimiterResult> delimiters(@RequestBody TextRequest r) {
        return delimiters.compare(r.text());
    }
}
