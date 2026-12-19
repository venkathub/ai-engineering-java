package com.aiengineering.llm_fundamentals.infrastructure.openai;

import com.aiengineering.llm.chat.StreamChunk;
import reactor.core.publisher.Flux;
import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm.chat.OpenAiChat;
import com.aiengineering.plainllm.model.ModelRef;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * <b>Adapter</b>: OpenAI as a second {@link ChatProvider}.
 * <ul>
 *   <li><b>Why</b>: "provider differences" needs a second provider; the app's own chat model stays Anthropic.</li>
 *   <li><b>How</b>: the actual call goes through the {@link OpenAiChat} port, which the engine switch routes to Spring AI, plain Java or the
 *       official OpenAI SDK. This class only names the provider (id, label, model).</li>
 * </ul>
 */
@Component
@Order(2)
public class OpenAiChatProvider implements ChatProvider {
    private final OpenAiChat chat;
    private final ModelRef model;

    @Autowired   // two constructors: tell Spring which one it may call
    public OpenAiChatProvider(OpenAiChat chat, ModelRef openAiModelRef) {
        this.chat = chat;
        this.model = openAiModelRef;
    }

    /** For tests and plain use: a fixed model name. */
    public OpenAiChatProvider(OpenAiChat chat, String model) {
        this(chat, new ModelRef("openai", model));
    }

    @Override public String id() { return "openai"; }

    @Override public String displayName() { return "OpenAI"; }

    @Override public String model() { return model.get(); }
    @Override public String configuredModel() { return model.configured(); }
    @Override public String modelNotice() { return model.notice(); }
    @Override public String modelSuggestion() { return model.suggestion(); }
    @Override public void useModel(String m) { model.use(m); }
    @Override public void resetModel() { model.reset(); }

    @Override
    public ChatOutcome call(String prompt) {
        return chat.call(prompt, null, null);
    }

    @Override
    public Flux<StreamChunk> stream(String prompt) {
        return chat.stream(prompt, null, null);
    }

    @Override
    public ChatOutcome call(String prompt, Double temperature, Double topP) {
        return chat.call(prompt, temperature, topP);
    }
}
