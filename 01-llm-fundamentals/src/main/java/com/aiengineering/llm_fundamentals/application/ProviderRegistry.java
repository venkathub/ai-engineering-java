package com.aiengineering.llm_fundamentals.application;

import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import org.springframework.stereotype.Component;

import java.util.List;

/** Every registered {@link ChatProvider}, in adapter order. Adding a provider needs no change here. */
@Component
public class ProviderRegistry {
    private final List<ChatProvider> providers;

    public ProviderRegistry(List<ChatProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    public List<ChatProvider> all() {
        return providers;
    }

    public ChatProvider get(String id) {
        return providers.stream().filter(p -> p.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No provider named '" + id + "'. Available: "
                        + providers.stream().map(ChatProvider::id).toList()));
    }
}
