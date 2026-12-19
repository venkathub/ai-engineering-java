package com.aiengineering.llm_fundamentals.domain.port;

import java.util.List;

/** The providers built from {@code lab.gateways}: a holder, because how many there are is decided by configuration, not by code. */
public record GatewayProviders(List<ChatProvider> providers) {}
