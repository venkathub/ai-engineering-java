package com.aiengineering.trace;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The plain Java and SDK engines have no advisor, so they attach their prompt to the model observation (key "app.prompt") and the trace handler
 * turns it into the same layers the "What the model received" view shows for Spring AI.
 */
class PromptTapTest {
    @Test
    void aPromptAttachedToAModelObservationBecomesTheXrayLayers() {
        var store = new TraceStore();
        store.begin("t1", "GET", "/chat");
        var registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new TraceSpanHandler(store));
        MDC.put("traceId", "t1");
        try {
            Observation obs = Observation.createNotStarted("gen_ai.client.operation", registry).start();
            obs.getContext().put("app.prompt", List.of(
                    Map.of("kind", "system", "text", "You are a tutor."),
                    Map.of("kind", "memory", "text", "user: my name is Ravi"),
                    Map.of("kind", "memory", "text", "assistant: hello Ravi"),
                    Map.of("kind", "you", "text", "What is my name?")));
            obs.stop();
        } finally {
            MDC.remove("traceId");
        }
        var prompts = store.get("t1").toDto().prompts();
        assertThat(prompts).hasSize(1);
        var segs = prompts.get(0).segments();
        assertThat(segs).extracting(TraceStore.SegmentDto::kind).containsExactly("system", "memory", "you");
        assertThat(segs.get(0).text()).isEqualTo("You are a tutor.");
        assertThat(segs.get(1).text()).contains("my name is Ravi").contains("hello Ravi");
        assertThat(segs.get(2).text()).isEqualTo("What is my name?");
        assertThat(prompts.get(0).totalTokens()).isPositive();
    }

    @Test
    void aModelCallWithoutAPromptLeavesTheXrayEmptyAndNothingBreaks() {
        var store = new TraceStore();
        store.begin("t2", "GET", "/chat");
        var registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new TraceSpanHandler(store));
        MDC.put("traceId", "t2");
        try {
            Observation.createNotStarted("gen_ai.client.operation", registry).start().stop();
        } finally {
            MDC.remove("traceId");
        }
        assertThat(store.get("t2").toDto().prompts()).isEmpty();
    }

    @Test
    void aSpringAiModelCalledWithoutAChatClientStillShowsItsPromptInTheXray() {
        var store = new TraceStore();
        store.begin("t3", "POST", "/extract");
        var registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new TraceSpanHandler(store));
        MDC.put("traceId", "t3");
        try {
            var prompt = new org.springframework.ai.chat.prompt.Prompt(List.of(
                    new org.springframework.ai.chat.messages.SystemMessage("Extract the invoice."),
                    new org.springframework.ai.chat.messages.UserMessage("INV-9 total 20 EUR")));
            var ctx = org.springframework.ai.chat.observation.ChatModelObservationContext.builder().prompt(prompt)
                    .provider("openai").build();
            Observation.start("gen_ai.client.operation", () -> ctx, registry).stop();
        } finally {
            MDC.remove("traceId");
        }
        var prompts = store.get("t3").toDto().prompts();
        assertThat(prompts).hasSize(1);
        assertThat(prompts.get(0).segments()).extracting(TraceStore.SegmentDto::kind).containsExactly("system", "you");
    }

    @Test
    void aSpringAiModelCallInsideAChatClientIsNotCapturedTwice() {
        var store = new TraceStore();
        store.begin("t4", "POST", "/extract");
        var registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new TraceSpanHandler(store));
        MDC.put("traceId", "t4");
        try {
            Observation client = Observation.createNotStarted("spring.ai.chat.client", registry).start();
            try (Observation.Scope ignored = client.openScope()) {
                var prompt = new org.springframework.ai.chat.prompt.Prompt(List.of(new org.springframework.ai.chat.messages.UserMessage("hi")));
                var ctx = org.springframework.ai.chat.observation.ChatModelObservationContext.builder().prompt(prompt).provider("anthropic").build();
                Observation.start("gen_ai.client.operation", () -> ctx, registry).stop();
            }
            client.stop();
        } finally {
            MDC.remove("traceId");
        }
        assertThat(store.get("t4").toDto().prompts()).as("the advisor records this one, the handler must not add a second").isEmpty();
    }

    @Test
    void anHttpStepWithNoCurrentObservationNestsUnderTheOpenModelStep() {
        var store = new TraceStore();
        store.begin("t5", "POST", "/extract/stream");
        var registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new TraceSpanHandler(store));
        MDC.put("traceId", "t5");
        try {
            Observation model = Observation.createNotStarted("gen_ai.client.operation", registry).start();   // started, but its scope is not open (reactive stream)
            Observation http = Observation.createNotStarted("http.client.requests", registry).start();
            http.stop();
            model.stop();
        } finally {
            MDC.remove("traceId");
        }
        var spans = store.get("t5").toDto().spans();
        var modelSpan = spans.stream().filter(sp -> sp.name().equals("gen_ai.client.operation")).findFirst().orElseThrow();
        var httpSpan = spans.stream().filter(sp -> sp.name().equals("http.client.requests")).findFirst().orElseThrow();
        assertThat(httpSpan.parent()).isEqualTo(modelSpan.id());
        assertThat(httpSpan.depth()).isEqualTo(modelSpan.depth() + 1);
    }
}
