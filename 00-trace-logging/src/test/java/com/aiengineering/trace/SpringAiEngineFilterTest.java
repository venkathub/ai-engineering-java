package com.aiengineering.trace;

import io.micrometer.observation.Observation;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.observation.ChatModelObservationContext;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import static org.assertj.core.api.Assertions.assertThat;

class SpringAiEngineFilterTest {
    @Test
    void stampsSpringAiChatSpansAndNothingElse() {
        var f = new SpringAiEngineFilter();
        var chat = ChatModelObservationContext.builder().prompt(new Prompt("hi", ChatOptions.builder().model("m").build())).provider("anthropic").build();
        assertThat(f.map(chat).getLowCardinalityKeyValue("app.llm.engine").getValue()).isEqualTo("springai");
        var other = new Observation.Context();
        assertThat(f.map(other).getLowCardinalityKeyValue("app.llm.engine")).isNull();
    }
}
