package com.aiengineering.llm.fallback;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.plainllm.LlmHttpException;
import com.aiengineering.plainllm.model.ModelFallback;
import com.aiengineering.plainllm.model.ModelRef;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Claude gets the same recovery as OpenAI: a retired model is replaced from Anthropic's own list, once, and the stream is not duplicated. */
class RetiredClaudeModelTest {
    private final ModelRef ref = new ModelRef("anthropic", "claude-sonnet-4-5");
    private final List<String> used = new ArrayList<>();

    /** A fake Claude: the old model answers "not_found", any other model answers. */
    private LlmChat claude(boolean streamFailsLate) {
        return new LlmChat() {
            @Override public ChatOutcome complete(ChatRequest request) {
                used.add(ref.get());
                if (ref.get().equals("claude-sonnet-4-5")) throw new LlmHttpException(404, "not_found_error: model: claude-sonnet-4-5", null);
                return new ChatOutcome("ok on " + ref.get(), 1L, 1L, "end_turn");
            }
            @Override public Flux<StreamChunk> stream(String system, String userText) {
                used.add(ref.get());
                if (ref.get().equals("claude-sonnet-4-5")) {
                    return streamFailsLate ? Flux.<StreamChunk>just(new StreamChunk.Text("partial")).concatWith(Flux.error(new LlmHttpException(404, "model not found", null)))
                            : Flux.error(new LlmHttpException(404, "not_found_error: model: claude-sonnet-4-5", null));
                }
                return Flux.just(new StreamChunk.Text("fine"));
            }
            @Override public String activeProvider() { return "fake"; }
        };
    }

    private ModelFallback fallback(ModelFallback.Mode mode) {
        return new ModelFallback(ref, () -> List.of("claude-sonnet-4-5", "claude-sonnet-5-5", "claude-opus-5-5", "claude-haiku-5-5"), List.of(), mode);
    }

    @Test
    void aRetiredClaudeModelIsReplacedByTheNewestOfTheSameTier() {
        var chat = new ModelFallbackLlmChat(claude(false), fallback(ModelFallback.Mode.AUTO));
        assertThat(chat.complete(ChatRequest.ofUser(null, "hi")).answer()).isEqualTo("ok on claude-sonnet-5-5");   // sonnet stays sonnet: not opus, not haiku
        assertThat(used).containsExactly("claude-sonnet-4-5", "claude-sonnet-5-5");
        assertThat(ref.configured()).isEqualTo("claude-sonnet-4-5");
    }

    @Test
    void aStreamThatFailsBeforeItsFirstWordIsRetriedButOneThatAlreadySpokeIsNot() {
        var early = new ModelFallbackLlmChat(claude(false), fallback(ModelFallback.Mode.AUTO));
        assertThat(early.stream(null, "hi").collectList().block()).containsExactly(new StreamChunk.Text("fine"));

        ref.reset();
        used.clear();
        var late = new ModelFallbackLlmChat(claude(true), fallback(ModelFallback.Mode.AUTO));
        var heard = new ArrayList<String>();
        assertThatThrownBy(() -> late.stream(null, "hi").doOnNext(c -> heard.add(c.toString())).collectList().block()).hasMessageContaining("model not found");   // no restart: words would repeat
        assertThat(used).containsExactly("claude-sonnet-4-5");                       // not opened a second time
        assertThat(heard).hasSize(1);                                                // the reader heard "partial" once, never twice
        assertThat(ref.get()).isEqualTo("claude-sonnet-5-5");                        // but the model is replaced, so the next request works
        assertThat(late.stream(null, "hi").collectList().block()).containsExactly(new StreamChunk.Text("fine"));
        assertThat(used).containsExactly("claude-sonnet-4-5", "claude-sonnet-5-5");
    }

    @Test
    void aLateFailureThatIsNotAModelGoneAnswerChangesNothing() {
        var chat = new ModelFallbackLlmChat(new LlmChat() {
            @Override public ChatOutcome complete(ChatRequest request) { throw new UnsupportedOperationException(); }
            @Override public Flux<StreamChunk> stream(String system, String userText) {
                return Flux.<StreamChunk>just(new StreamChunk.Text("partial")).concatWith(Flux.error(new LlmHttpException(503, "model service unavailable", null)));
            }
            @Override public String activeProvider() { return "fake"; }
        }, new ModelFallback(ref, () -> { throw new AssertionError("must not even list models"); }, List.of(), ModelFallback.Mode.AUTO));
        assertThatThrownBy(() -> chat.stream(null, "hi").collectList().block()).hasMessageContaining("unavailable");
        assertThat(ref.get()).isEqualTo("claude-sonnet-4-5");
    }

    @Test
    void suggestModeLeavesTheErrorAndTheModelAloneAndRecordsTheProposal() {
        var chat = new ModelFallbackLlmChat(claude(false), fallback(ModelFallback.Mode.SUGGEST));
        assertThatThrownBy(() -> chat.complete(ChatRequest.ofUser(null, "hi"))).hasMessageContaining("not_found_error");
        assertThat(ref.get()).isEqualTo("claude-sonnet-4-5");
        assertThat(ref.suggestion()).contains("claude-sonnet-5-5");
    }

    /** The API journal wraps beans in a CGLIB class proxy (not final, so it can). Recovery and the stream rule must behave the same through it. */
    @Test
    void recoveryStillWorksWhenTheDecoratorIsWrappedInTheTracersClassProxy() {
        var pf = new org.springframework.aop.framework.ProxyFactory(new ModelFallbackLlmChat(claude(false), fallback(ModelFallback.Mode.AUTO)));
        pf.setProxyTargetClass(true);
        pf.addAdvice((org.aopalliance.intercept.MethodInterceptor) org.aopalliance.intercept.MethodInvocation::proceed);
        var chat = (LlmChat) pf.getProxy(getClass().getClassLoader());
        assertThat(chat).isNotInstanceOf(java.lang.reflect.Proxy.class).isInstanceOf(ModelFallbackLlmChat.class);   // a real subclass
        assertThat(chat.complete(ChatRequest.ofUser(null, "hi")).answer()).isEqualTo("ok on claude-sonnet-5-5");
        assertThat(used).containsExactly("claude-sonnet-4-5", "claude-sonnet-5-5");

        ref.reset();
        used.clear();
        var pf2 = new org.springframework.aop.framework.ProxyFactory(new ModelFallbackLlmChat(claude(true), fallback(ModelFallback.Mode.AUTO)));
        pf2.setProxyTargetClass(true);
        pf2.addAdvice((org.aopalliance.intercept.MethodInterceptor) org.aopalliance.intercept.MethodInvocation::proceed);
        var late = (LlmChat) pf2.getProxy(getClass().getClassLoader());
        assertThatThrownBy(() -> late.stream(null, "hi").collectList().block()).hasMessageContaining("model not found");   // still no restart
        assertThat(used).containsExactly("claude-sonnet-4-5");
    }
}
