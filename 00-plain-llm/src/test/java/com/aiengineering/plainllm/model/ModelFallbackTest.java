package com.aiengineering.plainllm.model;

import com.aiengineering.plainllm.LlmHttpException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ModelFallbackTest {
    private static final Throwable GONE = new LlmHttpException(404, "The model `gpt-4o-mini` does not exist or you do not have access to it.", null);

    @Test
    void retiredModelMessagesAreRecognisedWhateverTheEngineWrapsThemIn() {
        assertThat(ModelGone.looksRetired(GONE)).isTrue();
        assertThat(ModelGone.looksRetired(new RuntimeException("404: model_not_found"))).isTrue();                                   // Spring AI style
        assertThat(ModelGone.looksRetired(new RuntimeException("openai answered HTTP 404: The model has been deprecated"))).isTrue();  // SDK style
        assertThat(ModelGone.looksRetired(new RuntimeException("wrapper", new IllegalStateException("model 'x' was decommissioned")))).isTrue();
        assertThat(ModelGone.looksRetired(new RuntimeException("400: Upstream request failed: Model is unavailable."))).isTrue();     // OpenCode, as observed
        assertThat(ModelGone.looksRetired(new RuntimeException("400: deepseek/deepseek-v3-flash is not a valid model ID"))).isTrue();   // AICredits, as observed
    }

    @Test
    void otherFailuresAreNeverTreatedAsARetiredModel() {
        assertThat(ModelGone.looksRetired(new LlmHttpException(401, "Incorrect API key provided", null))).isFalse();
        assertThat(ModelGone.looksRetired(new RuntimeException("429: Free usage limit reached. Free models work in OpenCode"))).isFalse();
        assertThat(ModelGone.looksRetired(new RuntimeException("400: temperature is not supported for this model"))).isFalse();
        assertThat(ModelGone.looksRetired(new LlmHttpException(404, "Not Found", null))).isFalse();                                   // a wrong URL, no word "model"
        assertThat(ModelGone.looksRetired(new LlmHttpException(500, "model server crashed", null))).isFalse();
        assertThat(ModelGone.looksRetired(new RuntimeException("503: model service unavailable, try again"))).isFalse();              // an outage is not a retirement
        assertThat(ModelGone.looksRetired(null)).isFalse();
    }

    @Test
    void recoverSwitchesTheSharedModelAndExplainsIt() {
        var ref = new ModelRef("openai", "gpt-4o-mini");
        var fb = new ModelFallback(ref, () -> List.of("gpt-4o-mini", "gpt-5-mini", "gpt-5.4-mini"), List.of(), ModelFallback.Mode.AUTO);
        assertThat(fb.recover("gpt-4o-mini", GONE)).isTrue();
        assertThat(ref.get()).isEqualTo("gpt-5.4-mini");
        assertThat(ref.configured()).isEqualTo("gpt-4o-mini");
        assertThat(ref.replaced()).isTrue();
        assertThat(ref.notice()).contains("gpt-4o-mini").contains("gpt-5.4-mini").contains("openai").contains("set the model");
    }

    @Test
    void whenNothingFitsOrTheListFailsTheOriginalErrorStandsAndNothingChanges() {
        var ref = new ModelRef("openai", "gpt-4o-mini");
        assertThat(new ModelFallback(ref, () -> List.of("text-embedding-3-small"), List.of(), ModelFallback.Mode.AUTO).recover("gpt-4o-mini", GONE)).isFalse();
        assertThat(new ModelFallback(ref, () -> { throw new LlmHttpException(500, "down", null); }, List.of(), ModelFallback.Mode.AUTO).recover("gpt-4o-mini", GONE)).isFalse();
        assertThat(ref.get()).isEqualTo("gpt-4o-mini");
        assertThat(ref.notice()).isNull();
    }

    @Test
    void itCanBeSwitchedOffAndIgnoresUnrelatedErrors() {
        var ref = new ModelRef("openai", "gpt-4o-mini");
        assertThat(new ModelFallback(ref, () -> List.of("gpt-5-mini"), List.of(), ModelFallback.Mode.OFF).recover("gpt-4o-mini", GONE)).isFalse();
        assertThat(new ModelFallback(ref, () -> List.of("gpt-5-mini"), List.of(), ModelFallback.Mode.AUTO).recover("gpt-4o-mini", new LlmHttpException(401, "bad key", null))).isFalse();
        assertThat(ref.get()).isEqualTo("gpt-4o-mini");
    }

    @Test
    void twoCallsFailingTogetherSwitchOnlyOnce() {
        var ref = new ModelRef("openai", "gpt-4o-mini");
        var fb = new ModelFallback(ref, () -> List.of("gpt-5-mini", "gpt-6-mini"), List.of(), ModelFallback.Mode.AUTO);
        assertThat(fb.recover("gpt-4o-mini", GONE)).isTrue();
        assertThat(ref.get()).isEqualTo("gpt-6-mini");
        assertThat(fb.recover("gpt-4o-mini", GONE)).isTrue();      // a second caller that still holds the old failure just retries
        assertThat(ref.get()).isEqualTo("gpt-6-mini");
    }

    @Test
    void digitsInsideAModelOrRequestIdAreNotHttpStatusCodes() {
        // Real Anthropic answer for a retired model whose id contains "502" (2025 0219): it used to be read as a 502 outage and never recovered.
        assertThat(ModelGone.looksRetired(new RuntimeException("404 model: claude-3-7-sonnet-20250219 was not found. It was retired on 2026-02-19 "
                + "(request_id: req_011CiBCyw6HtLChBKvmYUrab, path: /v1/messages, type: not_found_error)"))).isTrue();
        assertThat(ModelGone.looksRetired(new RuntimeException("404 model: claude-x-1-4290401500-0 was not found"))).isTrue();
        // ... while the real codes still mean "not a retirement", with or without punctuation around them.
        assertThat(ModelGone.looksRetired(new RuntimeException("status=502 model gateway error"))).isFalse();
        assertThat(ModelGone.looksRetired(new RuntimeException("HTTP 429: model rate limit"))).isFalse();
        assertThat(ModelGone.looksRetired(new RuntimeException("model claude-3-7-sonnet-20250219: 503 service unavailable"))).isFalse();
    }
}
