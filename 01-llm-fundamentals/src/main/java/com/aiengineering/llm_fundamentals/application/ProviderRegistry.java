package com.aiengineering.llm_fundamentals.application;

import com.aiengineering.llm_fundamentals.domain.model.ProviderModelStatus;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.domain.port.GatewayProviders;
import com.aiengineering.llm_fundamentals.domain.rule.Inputs;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Every registered {@link ChatProvider}: the adapters that are Spring beans (Claude, OpenAI), then the gateways declared in
 * {@code lab.gateways} (see {@code GatewayConfig}). Adding a provider needs no change here.
 */
@Component
public class ProviderRegistry {
    private final List<ChatProvider> providers;

    @Autowired   // two constructors: tell Spring which one it may call
    public ProviderRegistry(List<ChatProvider> providers, ObjectProvider<GatewayProviders> gateways) {
        List<ChatProvider> all = new ArrayList<>(providers);
        GatewayProviders g = gateways.getIfAvailable();
        if (g != null) all.addAll(g.providers());
        this.providers = List.copyOf(all);
    }

    /** For tests and plain use: no gateways. */
    public ProviderRegistry(List<ChatProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    public List<ChatProvider> all() {
        return providers;
    }

    public ChatProvider get(String id) {
        // by id; the page streams by the lower-cased display name, so that is accepted too
        return providers.stream().filter(p -> p.id().equals(id)).findFirst()
                .or(() -> providers.stream().filter(p -> p.displayName().equalsIgnoreCase(id)).findFirst())
                .orElseThrow(() -> new IllegalArgumentException("No provider named '" + id + "'. Available: "
                        + providers.stream().map(ChatProvider::id).toList()));
    }

    /** Which model each provider uses now, and whether a retired one was replaced. */
    public List<ProviderModelStatus> modelStatus() {
        return providers.stream().map(p -> new ProviderModelStatus(p.displayName(), p.id(), p.model(), p.configuredModel(),
                !p.model().equals(p.configuredModel()), p.modelNotice(), p.modelSuggestion())).toList();
    }

    /** Applies a model to one provider (the id is validated: letters, digits and . _ - / : only). */
    public void useModel(String providerId, String model) {
        get(providerId).useModel(Inputs.providerModelId(model));
    }

    /** Back to the configured model for one provider, or for all of them when {@code providerId} is null. */
    public void resetModels(String providerId) {
        if (providerId == null || providerId.isBlank()) providers.forEach(ChatProvider::resetModel);
        else get(providerId).resetModel();
    }
}
