package com.aiengineering.providers;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProviderCatalogTest {
    @Test
    void knownProvidersHaveReadableNamesAndTheRightSdk() {
        assertThat(ProviderCatalog.displayName("anthropic")).isEqualTo("Claude");
        assertThat(ProviderCatalog.displayName("opencode")).isEqualTo("OpenCode");
        assertThat(ProviderCatalog.sdkLabel("anthropic")).isEqualTo("Anthropic SDK");
        assertThat(ProviderCatalog.sdkLabel("aicredits")).isEqualTo("OpenAI SDK");
    }

    @Test
    void anUnknownProviderIsShownAsItsIdAndAssumedOpenAiCompatible() {
        assertThat(ProviderCatalog.displayName("groq")).isEqualTo("groq");
        assertThat(ProviderCatalog.sdkLabel("groq")).isEqualTo("OpenAI SDK");
        assertThat(ProviderCatalog.displayName(null)).isEqualTo("Model");
    }

    @Test
    void theKeyPatternCoversEveryKnownPrefixAndNotOrdinaryWords() {
        var p = ProviderCatalog.keyPattern(8, "A-Za-z0-9_\\-");
        for (String key : new String[]{"oc_sk_abcdefgh1234", "sk-ant-api03-abcdefgh", "sk-live-abcdefgh12", "sk-proj-abcdefgh12"})
            assertThat(p.matcher("x " + key + " y").find()).as(key).isTrue();
        assertThat(p.matcher("the task-force sk-1 is ok").find()).isFalse();
    }

    @Test
    void theMoreSpecificPrefixComesFirst() {
        assertThat(ProviderCatalog.keyPrefixes().indexOf("sk-ant-")).isLessThan(ProviderCatalog.keyPrefixes().indexOf("sk-"));
    }
}
