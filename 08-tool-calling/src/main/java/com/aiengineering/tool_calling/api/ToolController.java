package com.aiengineering.tool_calling.api;

import com.aiengineering.tool_calling.application.ToolService;
import com.aiengineering.tool_calling.domain.model.DefinitionView;
import com.aiengineering.tool_calling.domain.model.DirectCall;
import com.aiengineering.tool_calling.domain.model.Experiment;
import com.aiengineering.tool_calling.domain.model.FrameworkRun;
import com.aiengineering.tool_calling.domain.model.Settings;
import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.ToolRun;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * The tools and the two ways to run them.
 * <pre>
 *   GET  /tools?descriptions=    the definitions as the model gets them       free
 *   GET  /tools/springai         the definitions Spring AI derives            free
 *   POST /tools/call             one tool request by hand                     free
 *   POST /ask                    the hand-written loop                        1 model call per round
 *   POST /ask/springai           Spring AI's loop                             model calls inside the framework
 *   POST /experiment             precise against bare descriptions            20 model calls
 *   GET  /settings               the limits in force                          free
 * </pre>
 * <b>{@code customer} is a request field in this lab.</b> A real service takes it from the signed-in user.
 */
@RestController
public class ToolController {
    public record Ask(String customer, String question, List<String> tools, String choice, String tool, Boolean parallel, Integer maxRounds, String descriptions) {}

    public record Call(String customer, String tool, JsonNode arguments) {}

    public record FrameworkAsk(String customer, String question) {}

    public record ExperimentRequest(String customer) {}

    private final ToolService service;

    public ToolController(ToolService service) {
        this.service = service;
    }

    @GetMapping("/tools")
    public DefinitionView tools(@RequestParam(required = false) String descriptions) {
        return service.definitions(descriptions);
    }

    @GetMapping("/tools/springai")
    public List<ToolDef> derived() {
        return service.derived();
    }

    @PostMapping("/tools/call")
    public DirectCall call(@RequestBody Call r) {
        return service.direct(r.customer(), r.tool(), r.arguments() == null || r.arguments().isNull() ? "{}" : r.arguments().toString());
    }

    @PostMapping("/ask")
    public ToolRun ask(@RequestBody Ask r) {
        return service.ask(r.customer(), r.question(), r.tools(), r.choice(), r.tool(), r.parallel(), r.maxRounds(), r.descriptions());
    }

    @PostMapping("/ask/springai")
    public FrameworkRun askWithFramework(@RequestBody FrameworkAsk r) {
        return service.askWithFramework(r.customer(), r.question());
    }

    @PostMapping("/experiment")
    public Experiment experiment(@RequestBody ExperimentRequest r) {
        return service.experiment(r.customer());
    }

    @GetMapping("/settings")
    public Settings settings() {
        return service.settings();
    }
}
