package com.aiengineering.tool_calling.infrastructure.springai;

import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.ToolKind;
import com.aiengineering.tool_calling.domain.port.FrameworkTools;
import com.aiengineering.tool_calling.domain.port.ToolGate;
import com.aiengineering.tool_calling.domain.rule.Catalogue;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * <b>Adapter</b>: the tool loop as Spring AI runs it.
 * <ul>
 *   <li><b>One call does everything</b>: {@code chatClient.prompt().user(question).tools(object).call()} sends the definitions,
 *       runs each tool the model asks for, sends the results and repeats until the model answers. This is the loop of
 *       {@code ToolLoop}, inside the framework.</li>
 *   <li><b>What you gain</b>: a few lines instead of a loop, and definitions that cannot drift from the code.</li>
 *   <li><b>What you give up</b>: the steps in between are not visible to the caller, the schema is only as strict as the Java
 *       types, and the loop has no limit unless you add one, as the advisor below does.</li>
 *   <li><b>What must not be given up</b>: the checks. They are in the gate the tools call, so they apply here too.</li>
 * </ul>
 */
@Component
public class SpringAiToolLoop implements FrameworkTools {
    private final ObjectProvider<ChatClient.Builder> clients;

    public SpringAiToolLoop(ObjectProvider<ChatClient.Builder> clients) {
        this.clients = clients;
    }

    @Override
    public Reply ask(String system, String question, int maxTokens, int maxModelCalls, ToolGate gate) {
        // Spring AI's loop has no limit of its own: it asks the model again for as long as the model asks for tools. This advisor
        // is that loop with one rule added: after maxModelCalls - 1 rounds of tools, the next tool request is not run and the
        // reply is returned as it is.
        AtomicInteger toolRounds = new AtomicInteger();
        ToolCallingAdvisor loop = ToolCallingAdvisor.builder()
                .toolExecutionEligibilityChecker(reply -> reply != null && reply.hasToolCalls() && toolRounds.incrementAndGet() < maxModelCalls)
                .build();
        ChatResponse response = clients.getObject().build().prompt().system(system).user(question)
                .options(ToolCallingChatOptions.builder().maxTokens(maxTokens))
                .advisors(loop)
                .tools(new AnnotatedShopTools()).toolContext(Map.of(AnnotatedShopTools.GATE, gate))
                .call().chatResponse();
        String answer = response == null || response.getResult() == null || response.getResult().getOutput() == null ? "" : response.getResult().getOutput().getText();
        var usage = response == null || response.getMetadata() == null ? null : response.getMetadata().getUsage();
        // A last reply that still asks for a tool means the limit ended the loop. Its text, if any, was written on the way to the
        // next tool, not as an answer.
        boolean unfinished = response != null && response.hasToolCalls();
        return new Reply(answer == null ? "" : answer, usage == null || usage.getPromptTokens() == null ? null : usage.getPromptTokens().longValue(),
                usage == null || usage.getCompletionTokens() == null ? null : usage.getCompletionTokens().longValue(), unfinished);
    }

    @Override
    public List<ToolDef> derived() {
        return Arrays.stream(ToolCallbacks.from(new AnnotatedShopTools())).map(c -> c.getToolDefinition())
                .map(d -> new ToolDef(d.name(), d.description(), d.inputSchema(), Catalogue.find(d.name()).map(ToolDef::kind).orElse(ToolKind.WRITE))).toList();
    }
}
