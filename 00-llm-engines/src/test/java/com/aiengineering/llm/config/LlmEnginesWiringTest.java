package com.aiengineering.llm.config;

import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.llm.chat.OpenAiChat;
import com.aiengineering.llm.config.LlmEnginesAutoConfiguration;
import com.aiengineering.llm.fallback.ModelFallbackLlmChat;
import com.aiengineering.llm.fallback.ModelFallbackOpenAiChat;
import com.aiengineering.plainllm.engine.EngineSwitch;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boots the auto-configuration in an empty app: the only test that proves the beans wire together (a missing {@code @Autowired} on a
 * second constructor once broke start-up while every unit test stayed green). Only what the app itself would not provide is faked (Spring AI's
 * chat beans). No key, no network: nothing is called.
 */
class LlmEnginesWiringTest {
    private final ApplicationContextRunner app = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(LlmEnginesAutoConfiguration.class, RestClientAutoConfiguration.class))
            .withBean(ObservationRegistry.class, ObservationRegistry::create)
            .withBean(ChatModel.class, () -> Mockito.mock(AnthropicChatModel.class))
            .withBean(ChatClient.Builder.class, () -> ChatClient.builder(Mockito.mock(ChatModel.class)))
            .withPropertyValues("spring.ai.anthropic.chat.options.model=claude-test", "spring.ai.anthropic.api-key=test-key", "lab.openai-model=gpt-test");

    @Test
    void theClaudeChatIsOneRouterAndFollowsTheEngineSwitch() {
        app.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            // the @Primary one: the provider switch (this app also has the OpenAI adapters) around the Claude router wrapped by the retired-model fallback
            assertThat(ctx.getBean(LlmChat.class)).isInstanceOf(com.aiengineering.llm.chat.ProviderLlmChat.class);
            assertThat(ctx.getBean(com.aiengineering.llm.chat.ProviderSwitch.class).current()).isEqualTo("anthropic");   // Claude unless the page switches it
            assertThat(ctx.getBean(com.aiengineering.llm.chat.ProviderSwitch.class).available()).containsExactly("anthropic", "openai");
            assertThat(ctx.getBean(EngineSwitch.class).current()).isEqualTo("springai");
        });
    }

    @Test
    void theStartEngineComesFromConfiguration() {
        app.withPropertyValues("app.llm.engine=sdk").run(ctx -> assertThat(ctx.getBean(EngineSwitch.class).current()).isEqualTo("sdk"));
    }

    @Test
    void openAiIsOfferedWhenSpringAisOpenAiStarterIsPresent() {
        app.run(ctx -> assertThat(ctx.getBean(OpenAiChat.class)).isInstanceOf(ModelFallbackOpenAiChat.class));
    }

    @Test
    void anAppWithNoLlmSettingsAtAllStillGetsSensibleDefaults() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(LlmEnginesAutoConfiguration.class, RestClientAutoConfiguration.class))
                .withBean(ObservationRegistry.class, ObservationRegistry::create)
                .withBean(ChatModel.class, () -> Mockito.mock(AnthropicChatModel.class))
                .withBean(ChatClient.Builder.class, () -> ChatClient.builder(Mockito.mock(ChatModel.class)))
                .run(ctx -> {
                    var env = ctx.getEnvironment();
                    assertThat(ctx).hasNotFailed();
                    assertThat(env.getProperty("spring.ai.anthropic.chat.options.model")).isEqualTo("claude-sonnet-5-5");
                    assertThat(env.getProperty("spring.ai.anthropic.chat.options.max-tokens")).isEqualTo("4096");
                    assertThat(env.getProperty("lab.models.mode")).isEqualTo("auto");
                    assertThat(ctx.getBean(EngineSwitch.class).current()).isEqualTo("springai");
                });
    }

    @Test
    void aModulesOwnSettingBeatsTheSharedDefault() {
        app.withPropertyValues("spring.ai.anthropic.chat.options.model=claude-other", "app.llm.engine=plain").run(ctx -> {
            assertThat(ctx.getEnvironment().getProperty("spring.ai.anthropic.chat.options.model")).isEqualTo("claude-other");
            assertThat(ctx.getBean(EngineSwitch.class).current()).isEqualTo("plain");
        });
    }
}
