package com.aiengineering.llm.chat;

import java.util.Map;

/**
 * The OpenAI-compatible gateways (OpenCode, AICredits, ...) that have a key, each as a ready {@link OpenAiChat} (three engines behind the engine switch,
 * retired-model recovery included). Offered by the provider switch next to Claude and OpenAI.
 *
 * @param byId  chat per gateway id, in configuration order
 * @param labels display name per gateway id, for the page's dropdown
 */
public record GatewayChats(Map<String, OpenAiChat> byId, Map<String, String> labels) {
    public static final GatewayChats NONE = new GatewayChats(Map.of(), Map.of());
}
