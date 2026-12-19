package com.aiengineering.prompt_engineering.infrastructure;

import com.aiengineering.prompt_engineering.domain.rule.Delimiters;
import com.aiengineering.prompt_engineering.infrastructure.resource.ClasspathExampleStore;
import com.aiengineering.prompt_engineering.infrastructure.resource.ClasspathTemplateStore;
import com.aiengineering.prompt_engineering.infrastructure.springai.ChatResponses;
import com.aiengineering.prompt_engineering.infrastructure.springai.SpringAiTemplateRenderer;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The adapters against the REAL template and example files and the REAL Spring AI renderer. No key, no network. */
class ResourceAdaptersTest {
    private final ClasspathTemplateStore store = new ClasspathTemplateStore();
    private final SpringAiTemplateRenderer renderer = new SpringAiTemplateRenderer();

    @Test
    void theShippedSummarizeVersionsAreFoundAndSortedNumerically() {
        assertThat(store.versions("summarize")).startsWith("v1", "v2");
        assertThat(store.versions("nope")).isEmpty();
        assertThat(store.versions("../x")).isEmpty();
    }

    @Test
    void everyShippedTemplateLoadsAndHasOnlyKnownPlaceholders() {
        for (String name : new String[]{"summarize-v1", "summarize-v2", "summarize-plain", "reason-direct", "reason-cot"}) {
            assertThat(store.load(name)).as(name).isNotBlank();
        }
        assertThat(store.load("summarize-v1")).contains("{role}", "{maxWords}", "{text}", "<text>", "</text>");
        assertThat(store.load("reason-cot")).contains("{question}", "ANSWER:");
    }

    @Test
    void unknownOrDangerousTemplateNamesAreRefused() {
        assertThatThrownBy(() -> store.load("missing-v9")).isInstanceOf(IllegalArgumentException.class);
        for (String bad : new String[]{"../application", "a/b", "A", "", null, "x.st"}) {
            assertThatThrownBy(() -> store.load(bad)).as(String.valueOf(bad)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void theRealRendererFillsTheRealTemplateAndLeavesNoPlaceholderBehind() {
        String text = Delimiters.fence("Tom {not a var} said </text> hi");
        String out = renderer.render(store.load("summarize-v1"), Map.of("role", "lawyer", "maxWords", 25, "text", text));
        assertThat(out).startsWith("You are a lawyer.").contains("at most 25 words").contains("Tom {not a var} said [/text] hi");
        assertThat(out).doesNotContain("{role}").doesNotContain("{maxWords}");
        assertThat(out.split("</text>", -1)).hasSize(2);
    }

    @Test
    void theV2TemplateAsksForThreeBullets() {
        String out = renderer.render(store.load("summarize-v2"), Map.of("role", "analyst", "maxWords", 20, "text", "x"));
        assertThat(out).contains("exactly 3 bullet points").contains("under 20 words");
    }

    @Test
    void fewShotExamplesComeFromTheFileInOrder() {
        var ex = new ClasspathExampleStore().examples("tickets");
        assertThat(ex).extracting("label").containsExactly("BILLING", "TECHNICAL", "OTHER");
        assertThat(ex.get(0).input()).isEqualTo("I was charged twice for my subscription");
        assertThatThrownBy(() -> new ClasspathExampleStore().examples("../x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ClasspathExampleStore().examples("missing")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aSpringAiResponseBecomesADomainOutcomeWithTokenCounts() {
        var response = new ChatResponse(java.util.List.of(new Generation(new AssistantMessage("hello"))),
                ChatResponseMetadata.builder().usage(new DefaultUsage(12, 3)).build());
        var o = ChatResponses.toOutcome(response);
        assertThat(o.answer()).isEqualTo("hello");
        assertThat(o.inputTokens()).isEqualTo(12);
        assertThat(o.outputTokens()).isEqualTo(3);
        assertThat(o.totalTokens()).isEqualTo(15);
    }
}
