package com.aiengineering.plainllm.model;

import com.aiengineering.plainllm.LlmHttpException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelRefTest {
    private static final Throwable GONE = new LlmHttpException(404, "The model `gpt-4o-mini` does not exist", null);

    @Test
    void aReplacementIsRememberedAcrossARestartAndForgottenOnReset(@TempDir Path dir) {
        Path file = dir.resolve("state").resolve("models.properties");
        var first = new ModelRef("openai", "gpt-4o-mini", file);
        new ModelFallback(first, () -> List.of("gpt-5-mini"), List.of(), ModelFallback.Mode.AUTO).recover("gpt-4o-mini", GONE);
        assertThat(Files.isRegularFile(file)).isTrue();

        var restarted = new ModelRef("openai", "gpt-4o-mini", file);              // a new process, same configuration
        assertThat(restarted.get()).isEqualTo("gpt-5-mini");
        assertThat(restarted.replaced()).isTrue();
        assertThat(restarted.notice()).contains("earlier run").contains("POST /lab/models/reset");

        restarted.reset();
        assertThat(restarted.get()).isEqualTo("gpt-4o-mini");
        assertThat(new ModelRef("openai", "gpt-4o-mini", file).get()).isEqualTo("gpt-4o-mini");
    }

    @Test
    void aRememberedReplacementIsIgnoredWhenTheConfiguredModelChanged(@TempDir Path dir) {
        Path file = dir.resolve("models.properties");
        new ModelRef("openai", "gpt-4o-mini", file).use("gpt-5-mini");
        assertThat(new ModelRef("openai", "gpt-4.1-mini", file).get()).isEqualTo("gpt-4.1-mini");   // you edited the configuration: it wins
        assertThat(new ModelRef("anthropic", "gpt-4o-mini", file).get()).isEqualTo("gpt-4o-mini");   // entries are per provider
    }

    @Test
    void anUnwritableStateFileNeverBreaksAModelCall(@TempDir Path dir) throws Exception {
        Path blocker = Files.createFile(dir.resolve("blocker"));
        var ref = new ModelRef("openai", "a-1", blocker.resolve("models.properties"));            // parent is a file, so it cannot be created
        ref.use("a-2");                                                                           // must not throw
        assertThat(ref.get()).isEqualTo("a-2");
    }

    @Test
    void suggestModeProposesButDoesNotSwitchUntilYouApplyIt() {
        var ref = new ModelRef("openai", "gpt-4o-mini");
        var fb = new ModelFallback(ref, () -> List.of("gpt-5-mini"), List.of(), ModelFallback.Mode.SUGGEST);
        assertThat(fb.recover("gpt-4o-mini", GONE)).isFalse();                                    // the caller reports the original error
        assertThat(ref.get()).isEqualTo("gpt-4o-mini");
        assertThat(ref.suggestion()).contains("gpt-5-mini").contains("POST /lab/models/use");
        ref.use("gpt-5-mini");
        assertThat(ref.get()).isEqualTo("gpt-5-mini");
        assertThat(ref.suggestion()).isNull();
        assertThat(ref.notice()).contains("by you");
    }

    @Test
    void theModeNamesAreChecked() {
        assertThat(ModelFallback.Mode.parse(null)).isEqualTo(ModelFallback.Mode.AUTO);
        assertThat(ModelFallback.Mode.parse(" Suggest ")).isEqualTo(ModelFallback.Mode.SUGGEST);
        assertThatThrownBy(() -> ModelFallback.Mode.parse("maybe")).hasMessageContaining("auto, suggest or off");
    }

    @Test
    void theNoticeNamesNewerTiersAndSaysWhenTheKindDiffers() {
        var ref = new ModelRef("openai", "gpt-4-turbo");
        ref.replace("gpt-4-turbo", "gpt-5.5", "gone", false, java.util.List.of("gpt-6.3-astra", "gpt-6.2-sol"));
        assertThat(ref.notice()).contains("gpt-5.5").contains("no model of the same kind").contains("gpt-6.3-astra, gpt-6.2-sol").contains("none was picked");
        var s = new ModelRef("openai", "gpt-4o");
        s.suggest("gpt-4o", "gpt-5.5", java.util.List.of("gpt-6.2-sol"));
        assertThat(s.suggestion()).contains("Suggested replacement: 'gpt-5.5'").contains("gpt-6.2-sol").contains("POST /lab/models/use");
    }
}
