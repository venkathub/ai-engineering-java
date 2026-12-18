package com.aiengineering.chat_memory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Multi-turn chat endpoint.
 *
 * <ul>
 *   <li><b>What</b>: POST /conversations/{id}/messages - sends a user message within a conversation.</li>
 *   <li><b>Why</b>: demonstrates "remembering" earlier turns ("my name is Asha" ... "what's my name?").</li>
 *   <li><b>When</b>: chatbots, assistants, support desks.</li>
 *   <li><b>Where</b>: REST layer; the conversation id is passed to the advisor as a request parameter.</li>
 *   <li><b>Who</b>: in production authorize that the caller OWNS the id (learner TODO) - otherwise users can read each other's chats.</li>
 *   <li><b>Which</b>: use opaque UUIDs for ids, never guessable numbers.</li>
 *   <li><b>How</b>: {@code advisors(a -> a.param(ChatMemory.CONVERSATION_ID, id))}.</li>
 * </ul>
 */
@RestController
public class ConversationController {
    private static final Logger log = LoggerFactory.getLogger(ConversationController.class);


    private final ChatClient chatClient;
    private final ChatMemory memory;

    public ConversationController(ChatClient memoryAwareChatClient, ChatMemory memory) {
        this.chatClient = memoryAwareChatClient;
        this.memory = memory;
    }

    /** Shows what is stored for a conversation - great for understanding what is re-sent to the model. */
    @GetMapping("/conversations/{id}/messages")
    public java.util.List<java.util.Map<String, String>> history(@PathVariable String id) {
        log.debug("history requested for conversation={}", id);
        return memory.get(id).stream()
                .map(m -> java.util.Map.of("role", m.getMessageType().name(), "text", String.valueOf(m.getText())))
                .toList();
    }

    @PostMapping("/conversations/{id}/messages")
    public String send(@PathVariable String id, @RequestBody String message) {
        log.debug("conversation={}: the memory advisor will LOAD stored messages before the call and SAVE this turn after it", id);
        // TODO(learner): verify the authenticated user owns conversation `id` before proceeding.
        return chatClient.prompt()
                .user(message)
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, id))
                .call()
                .content();
    }
}
