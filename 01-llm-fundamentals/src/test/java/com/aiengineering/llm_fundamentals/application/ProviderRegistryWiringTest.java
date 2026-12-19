package com.aiengineering.llm_fundamentals.application;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.domain.port.GatewayProviders;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Builds the registry the way Spring does (no unit test did, and a second constructor once made the whole app fail to start). */
class ProviderRegistryWiringTest {
    private static ChatProvider provider(String id, String model, String configured, String notice) {
        return new ChatProvider() {
            @Override public String id() { return id; }
            @Override public String displayName() { return id.toUpperCase(); }
            @Override public String model() { return model; }
            @Override public String configuredModel() { return configured; }
            @Override public String modelNotice() { return notice; }
            @Override public ChatOutcome call(String prompt) { return null; }
        };
    }

    @Test
    void springBuildsItFromBeanProvidersPlusTheConfiguredGateways() {
        new ApplicationContextRunner()
                .withUserConfiguration(ProviderRegistry.class)
                .withBean("claude", ChatProvider.class, () -> provider("anthropic", "m1", "m1", null))
                .withBean(GatewayProviders.class, () -> new GatewayProviders(List.of(provider("acme", "new-3", "old-1", "retired"))))
                .run(ctx -> {
                    var reg = ctx.getBean(ProviderRegistry.class);
                    assertThat(reg.all()).extracting(ChatProvider::id).containsExactly("anthropic", "acme");
                    assertThat(reg.get("ACME").id()).isEqualTo("acme");                    // the page streams by display name, lower-cased
                    assertThat(reg.modelStatus()).extracting("id", "replaced").containsExactly(
                            Tuple.tuple("anthropic", false), Tuple.tuple("acme", true));
                });
    }

    @Test
    void itAlsoWorksWithoutAnyGatewayConfigured() {
        new ApplicationContextRunner().withUserConfiguration(ProviderRegistry.class)
                .withBean("claude", ChatProvider.class, () -> provider("anthropic", "m1", "m1", null))
                .run(ctx -> assertThat(ctx.getBean(ProviderRegistry.class).all()).hasSize(1));
    }
}
