package com.aiengineering.tool_calling.application;

import com.aiengineering.tool_calling.domain.model.Choice;
import com.aiengineering.tool_calling.domain.model.Experiment;
import com.aiengineering.tool_calling.domain.model.ExperimentDetail;
import com.aiengineering.tool_calling.domain.model.ExperimentRow;
import com.aiengineering.tool_calling.domain.model.ModelReply;
import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.ToolRequest;
import com.aiengineering.tool_calling.domain.model.Turn;
import com.aiengineering.tool_calling.domain.rule.Arguments;
import com.aiengineering.tool_calling.domain.rule.Catalogue;
import com.aiengineering.tool_calling.domain.rule.Probes;
import com.aiengineering.tool_calling.domain.rule.Prompts;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Measures what the tool descriptions are worth: ten fixed customer sentences, asked once with the precise definitions and once with
 * the bare ones.
 * <ul>
 *   <li><b>One model call per sentence and style</b> (20 in all), at most one tool request each. <b>No tool is run</b>: only the
 *       model's first choice is looked at, so the experiment changes nothing in the shop.</li>
 *   <li><b>Two counts</b>: did the model pick the tool a person would pick, and do its arguments pass the precise check. The second
 *       shows what the schema details (the order id pattern, the allowed statuses, "a number in kilograms") are for.</li>
 *   <li><b>What it is not</b>: ten sentences written by the author of the tools, one run. A model's choice can differ between runs.
 *       Proper evaluation is module 13.</li>
 * </ul>
 */
@Component
public class DescriptionExperiment {
    private static final List<String> STYLES = List.of("precise", "bare");
    private final ModelTurn model;

    public DescriptionExperiment(ModelTurn model) {
        this.model = model;
    }

    public Experiment run(String customer) {
        long start = System.nanoTime();
        List<ExperimentRow> rows = new ArrayList<>();
        Map<String, ExperimentDetail> details = new LinkedHashMap<>();
        for (Probes.Probe probe : Probes.ALL) {
            details.put(probe.question(), new ExperimentDetail(probe.question(), probe.expected(), new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashMap<>()));
        }
        int modelCalls = 0;
        for (String style : STYLES) {
            List<ToolDef> tools = Catalogue.of(style);
            int right = 0;
            int valid = 0;
            int none = 0;
            long in = 0;
            long out = 0;
            for (Probes.Probe probe : Probes.ALL) {
                ModelReply reply = model.ask(Prompts.SYSTEM, List.of(new Turn.User(probe.question())), tools, Choice.AUTO, 200, false);
                modelCalls++;
                in += reply.inputTokens();
                out += reply.outputTokens();
                ExperimentDetail detail = details.get(probe.question());
                if (reply.calls().isEmpty()) {
                    none++;
                    detail.picked().put(style, "(no tool)");
                    detail.arguments().put(style, "");
                    detail.valid().put(style, false);
                    continue;
                }
                ToolRequest first = reply.calls().get(0);
                boolean ok = Catalogue.find(first.name()).map(t -> Arguments.problem(t.schema(), first.arguments()) == null).orElse(false);
                if (first.name().equals(probe.expected())) right++;
                if (ok) valid++;
                detail.picked().put(style, first.name());
                detail.arguments().put(style, first.arguments());
                detail.valid().put(style, ok);
            }
            rows.add(new ExperimentRow(style, Probes.ALL.size(), right, valid, none, in, out, ToolLoop.definitionTokens(tools)));
        }
        return new Experiment(customer, modelCalls, (System.nanoTime() - start) / 1_000_000, rows, new ArrayList<>(details.values()),
                "One run of ten sentences. No tool was run. A model can choose differently the next time.");
    }
}
