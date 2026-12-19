package com.aiengineering.llm_fundamentals.infrastructure;

import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.model.StreamChunk;
import com.aiengineering.llm_fundamentals.infrastructure.openai.GatewayChatProvider;
import reactor.core.publisher.Flux;
import com.aiengineering.llm_fundamentals.domain.port.OpenAiChat;
import com.aiengineering.llm_fundamentals.infrastructure.openai.OpenAiChatProvider;
import com.aiengineering.plainllm.engine.EngineRouter;
import com.aiengineering.plainllm.engine.EngineSwitch;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The OpenAI provider is only a name plus the {@link OpenAiChat} port; the engine switch decides who answers. */
class OpenAiChatProviderTest {
    @Test
    void theProviderNamesItselfAndDelegatesThroughTheRoutedPort() {
        var calls = new ArrayList<String>();
        OpenAiChat springai = fake(calls, "a", "springai");
        OpenAiChat plain = fake(calls, "b", "plain");
        OpenAiChat sdk = fake(calls, "c", "sdk");
        var engines = new EngineSwitch(EngineSwitch.ALL, "springai");
        var provider = new OpenAiChatProvider(EngineRouter.route(OpenAiChat.class, engines, Map.of("springai", springai, "plain", plain, "sdk", sdk)), "gpt-test");

        assertThat(provider.id()).isEqualTo("openai");
        assertThat(provider.displayName()).isEqualTo("OpenAI");
        assertThat(provider.model()).isEqualTo("gpt-test");
        assertThat(provider.call("hi").answer()).isEqualTo("a");
        assertThat(provider.call("hi", 0.5, 0.9).answer()).isEqualTo("a");
        engines.select("plain");
        assertThat(provider.call("hi").answer()).isEqualTo("b");
        engines.select("sdk");
        assertThat(provider.call("hi").answer()).isEqualTo("c");
        assertThat(calls).containsExactly("springai:hi:null:null", "springai:hi:0.5:0.9", "plain:hi:null:null", "sdk:hi:null:null");
    }

    /** A stand-in engine that records what it was asked and answers with {@code text}. */
    private static OpenAiChat fake(List<String> calls, String text, String name) {
        return new OpenAiChat() {
            @Override public ChatOutcome call(String p, Double t, Double k) { calls.add(name + ":" + p + ":" + t + ":" + k); return new ChatOutcome(text, 1L, 1L, "STOP"); }
            @Override public Flux<StreamChunk> stream(String p, Double t, Double k) { calls.add(name + "-stream"); return Flux.just(new StreamChunk.Text(text), new StreamChunk.Usage(1, 1)); }
        };
    }

    @Test
    void streamingFollowsTheSwitchToo() {
        var calls = new ArrayList<String>();
        var engines = new EngineSwitch(EngineSwitch.ALL, "plain");
        var provider = new OpenAiChatProvider(EngineRouter.route(OpenAiChat.class, engines,
                Map.of("springai", fake(calls, "a", "springai"), "plain", fake(calls, "b", "plain"), "sdk", fake(calls, "c", "sdk"))), "gpt-test");
        assertThat(provider.stream("hi").collectList().block()).containsExactly(new StreamChunk.Text("b"), new StreamChunk.Usage(1, 1));
        engines.select("sdk");
        provider.stream("hi").blockLast();
        assertThat(calls).containsExactly("plain-stream", "sdk-stream");
    }

    @Test
    void aFinishReasonIsOneSpellingWhicheverProviderSaidIt() {
        assertThat(new ChatOutcome("x", 1L, 1L, "STOP").finishReason()).isEqualTo("stop");
        assertThat(new ChatOutcome("x", 1L, 1L, null).finishReason()).isNull();
    }

    @Test
    void aGatewayNamesItselfAndGoesThroughTheSamePort() {
        var calls = new ArrayList<String>();
        var gateway = new GatewayChatProvider("opencode", "OpenCode", "kimi-k3", fake(calls, "z", "gw"));
        assertThat(gateway.id()).isEqualTo("opencode");
        assertThat(gateway.displayName()).isEqualTo("OpenCode");
        assertThat(gateway.model()).isEqualTo("kimi-k3");
        assertThat(gateway.call("hi").answer()).isEqualTo("z");
        assertThat(gateway.stream("hi").blockFirst()).isEqualTo(new StreamChunk.Text("z"));
    }
}
