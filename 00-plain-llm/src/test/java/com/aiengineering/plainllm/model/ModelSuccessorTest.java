package com.aiengineering.plainllm.model;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ModelSuccessorTest {
    /** A trimmed copy of what OpenAI's list looked like on 2026-12-19: snapshots, audio, codex and search variants mixed in. */
    private static final List<String> OPENAI = List.of("gpt-4o-mini", "gpt-4o-mini-transcribe", "gpt-4o-mini-tts-2025-12-15", "gpt-5.4", "gpt-5.4-nano",
            "gpt-5.4-mini", "gpt-5-mini", "gpt-5-mini-2025-08-07", "gpt-4.1-mini", "gpt-5.3-codex", "gpt-5.4-2026-03-05", "text-embedding-3-small");

    @Test
    void aRetiredMiniBecomesTheNewestMiniNotAnotherKindOfModel() {
        assertThat(ModelSuccessor.pick("gpt-4o-mini", OPENAI, List.of())).isEqualTo("gpt-5.4-mini");
    }

    @Test
    void variantsAndDatedSnapshotsNeverMatchByAccident() {
        // transcribe / tts / codex add a word; -2025-08-07 is a snapshot; none of them may win over the plain alias
        assertThat(ModelSuccessor.pick("gpt-4.1-mini", List.of("gpt-4o-mini-transcribe", "gpt-5-mini-2025-08-07", "gpt-5.3-codex"), List.of())).isNull();
        assertThat(ModelSuccessor.pick("gpt-4.1-mini", List.of("gpt-5-mini-2025-08-07", "gpt-5-mini"), List.of())).isEqualTo("gpt-5-mini");
    }

    @Test
    void aGatewayModelKeepsItsFamilyAndItsVendorPrefix() {
        var opencode = List.of("deepseek-v4.1-flash-free", "deepseek-v4.1-flash", "deepseek-v4-pro", "deepseek-v4.2-flash", "gemini-3.8-flash", "deepseek-v5-flash-1214");
        assertThat(ModelSuccessor.pick("deepseek-v4.1-flash", opencode, List.of())).isEqualTo("deepseek-v4.2-flash");
        var aicredits = List.of("deepseek/deepseek-v4.1-flash", "deepseek/deepseek-v4.3-flash", "google/gemini-9-flash", "other/deepseek-v9-flash");
        assertThat(ModelSuccessor.pick("deepseek/deepseek-v4.1-flash", aicredits, List.of())).isEqualTo("deepseek/deepseek-v4.3-flash");
    }

    @Test
    void versionsAreComparedAsNumbersNotText() {
        assertThat(ModelSuccessor.pick("claude-sonnet-4-5", List.of("claude-sonnet-4-5", "claude-sonnet-5-5", "claude-sonnet-10", "claude-opus-9"), List.of()))
                .isEqualTo("claude-sonnet-10");
        assertThat(ModelSuccessor.pick("claude-3-5-sonnet-20241022", List.of("claude-sonnet-5-5", "claude-haiku-5-5"), List.of())).isEqualTo("claude-sonnet-5-5");
    }

    @Test
    void ifNothingIsNewerTheClosestOlderSiblingIsUsed() {
        assertThat(ModelSuccessor.pick("gpt-9-mini", List.of("gpt-5-mini", "gpt-4-mini", "gpt-9-mini"), List.of())).isEqualTo("gpt-5-mini");
    }

    @Test
    void configuredFallbacksBeatTheHeuristicButOnlyIfTheProviderOffersThem() {
        assertThat(ModelSuccessor.pick("gpt-4o-mini", OPENAI, List.of("not-offered", "gpt-5-mini"))).isEqualTo("gpt-5-mini");
    }

    @Test
    void noCandidateMeansNoSwap() {
        assertThat(ModelSuccessor.pick("gpt-4o-mini", List.of("text-embedding-3-small"), List.of())).isNull();
        assertThat(ModelSuccessor.pick("gpt-4o-mini", List.of(), List.of())).isNull();
        assertThat(ModelSuccessor.pick(null, OPENAI, List.of())).isNull();
        assertThat(ModelSuccessor.pick("gpt-4o-mini", null, List.of())).isNull();
    }

    @Test
    void aSnapshotThatRetiresIsReplacedByTheAliasNotByAnotherSnapshot() {
        assertThat(ModelSuccessor.pick("gpt-4-0314", List.of("gpt-5.5-2026-04-23", "gpt-5.5", "gpt-5.4"), List.of())).isEqualTo("gpt-5.5");
        assertThat(ModelSuccessor.pick("gpt-4-0314", List.of("gpt-5.5-2026-04-23", "gpt-5.4"), List.of())).isEqualTo("gpt-5.5-2026-04-23");   // no alias offered: the snapshot is all there is
    }
}
