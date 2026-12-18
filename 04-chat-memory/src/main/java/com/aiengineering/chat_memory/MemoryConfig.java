package com.aiengineering.chat_memory;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires chat memory into the ChatClient.
 *
 * <ul>
 *   <li><b>What</b>: a ChatClient whose every call automatically loads/saves conversation history.</li>
 *   <li><b>Why</b>: keeps wiring in one place so controllers stay thin.</li>
 *   <li><b>When</b>: application start-up.</li>
 *   <li><b>Where</b>: the {@link ChatMemory} bean (sliding window over a JDBC repository) is auto-configured.</li>
 *   <li><b>Who</b>: platform team decides retention/window; privacy team decides what may be stored.</li>
 *   <li><b>Which</b>: window size trades cost/latency against context quality (default window is auto-configured).</li>
 *   <li><b>How</b>: {@link MessageChatMemoryAdvisor} added as a default advisor.</li>
 * </ul>
 */
@Configuration
public class MemoryConfig {

    @Bean
    ChatClient memoryAwareChatClient(ChatClient.Builder builder, ChatMemory memory) {
        return builder.defaultAdvisors(MessageChatMemoryAdvisor.builder(memory).build()).build();
    }
}
