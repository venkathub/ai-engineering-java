package com.aiengineering.llm.springai;

import com.aiengineering.llm.chat.LlmToolChat;
import com.aiengineering.llm.chat.ToolCall;
import com.aiengineering.llm.chat.ToolOutcome;
import com.aiengineering.llm.chat.ToolRequest;
import com.aiengineering.llm.chat.ToolTurn;
import com.anthropic.models.messages.ToolChoice;
import com.anthropic.models.messages.ToolChoiceAny;
import com.anthropic.models.messages.ToolChoiceAuto;
import com.anthropic.models.messages.ToolChoiceNone;
import com.anthropic.models.messages.ToolChoiceTool;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.stereotype.Component;

/**
 * <b>Adapter</b>: tool calls through Spring AI's {@link ChatModel}, one model call at a time.
 * <ul>
 *   <li><b>The chat model does not run tools.</b> In Spring AI 2 it only tells the provider which tools exist and reports the calls
 *       the model asked for. Running them and calling again is done by an advisor on {@code ChatClient}. This adapter talks to the
 *       model directly, so the application keeps the loop.</li>
 *   <li><b>A tool is declared through a {@link ToolCallback}</b>, which pairs a definition with code. Only the definition is used
 *       here; the code half refuses to run, so a tool can never be executed behind the application's back.</li>
 *   <li><b>History</b>: an {@link AssistantMessage} carries the earlier tool calls, a {@link ToolResponseMessage} their results.
 *       Spring AI's result has no error flag, so a failed call is marked in its text only.</li>
 *   <li><b>An empty reply loses its numbers.</b> When the model returns no content at all, Spring AI hands back a response
 *       without usage or stop reason, so this engine reports 0 tokens for it. The other two engines report the real figures.</li>
 *   <li>{@code tool_choice} is the one option for which Spring AI asks for the provider SDK's own type.</li>
 * </ul>
 */
@Component
public class SpringAiLlmToolChat implements LlmToolChat {
    private final ChatModel chatModel;
    private volatile Supplier<String> model;   // null = the model the ChatModel was configured with

    public SpringAiLlmToolChat(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    /** Reads the model from a shared holder on every request (see {@code ModelRef}). */
    public SpringAiLlmToolChat withModel(Supplier<String> model) {
        this.model = model;
        return this;
    }

    @Override
    public ToolOutcome complete(ToolRequest req) {
        // Start from the options the model was configured with (max tokens, model, timeouts). Options given with a prompt replace
        // the configured ones as a whole in Spring AI; they are not merged. A fresh builder would silently use Spring AI's defaults.
        var options = chatModel instanceof AnthropicChatModel configured ? configured.getOptions().mutate() : AnthropicChatOptions.builder();
        Supplier<String> current = model;
        if (current != null) options.model(current.get());
        if (req.maxTokens() != null) options.maxTokens(req.maxTokens());
        if (!req.tools().isEmpty()) {
            options.toolCallbacks(req.tools().stream().map(t -> declared(t.name(), t.description(), t.inputSchema())).toList());
            options.toolChoice(choice(req));
        }
        List<Message> messages = new ArrayList<>();
        if (req.system() != null && !req.system().isBlank()) messages.add(new SystemMessage(req.system()));
        for (ToolTurn turn : req.turns()) {
            switch (turn) {
                case ToolTurn.User u -> messages.add(new UserMessage(u.text()));
                case ToolTurn.Assistant a -> messages.add(AssistantMessage.builder().content(a.text() == null || a.text().isBlank() ? "" : a.text())
                        .toolCalls(a.calls().stream().map(c -> new AssistantMessage.ToolCall(c.id(), "function", c.name(), c.arguments())).toList()).build());
                case ToolTurn.Results r -> messages.add(ToolResponseMessage.builder().responses(r.results().stream()
                        .map(x -> new ToolResponseMessage.ToolResponse(x.callId(), x.name(), x.error() ? "ERROR: " + x.content() : x.content())).toList()).build());
            }
        }
        ChatResponse response = chatModel.call(new Prompt(messages, options.build()));
        if (response == null) return new ToolOutcome("", List.of(), null, null, null);
        var outcome = ChatResponses.toOutcome(response);
        List<ToolCall> calls = new ArrayList<>();
        if (response.getResult() != null && response.getResult().getOutput() != null) {
            for (AssistantMessage.ToolCall c : response.getResult().getOutput().getToolCalls()) calls.add(new ToolCall(c.id(), c.name(), c.arguments()));
        }
        return new ToolOutcome(outcome.answer(), calls, outcome.inputTokens(), outcome.outputTokens(), outcome.finishReason());
    }

    private static ToolChoice choice(ToolRequest req) {
        boolean one = !req.parallel();
        return switch (req.choice().mode()) {
            case "any" -> ToolChoice.ofAny(ToolChoiceAny.builder().disableParallelToolUse(one).build());
            case "tool" -> ToolChoice.ofTool(ToolChoiceTool.builder().name(req.choice().name()).disableParallelToolUse(one).build());
            case "none" -> ToolChoice.ofNone(ToolChoiceNone.builder().build());
            default -> ToolChoice.ofAuto(ToolChoiceAuto.builder().disableParallelToolUse(one).build());
        };
    }

    /** A callback that only declares: the definition goes to the model, and the code half is never meant to be reached. */
    private static ToolCallback declared(String name, String description, String inputSchema) {
        ToolDefinition definition = ToolDefinition.builder().name(name).description(description).inputSchema(inputSchema).build();
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return definition;
            }

            @Override
            public String call(String toolInput) {
                throw new IllegalStateException("Tool " + name + " is run by the application, not by the framework.");
            }
        };
    }

    @Override
    public String activeProvider() {
        return chatModel.getClass().getSimpleName();
    }
}
