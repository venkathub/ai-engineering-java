package com.aiengineering.chat_memory.api;

import com.aiengineering.chat_memory.application.ChatService;
import com.aiengineering.chat_memory.domain.model.ConversationInfo;
import com.aiengineering.chat_memory.domain.model.Deleted;
import com.aiengineering.chat_memory.domain.model.History;
import com.aiengineering.chat_memory.domain.model.MemorySettings;
import com.aiengineering.chat_memory.domain.model.Outgoing;
import com.aiengineering.chat_memory.domain.model.SendResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Multi-turn chat over HTTP. Only {@code POST .../messages} calls the model; everything else is free.
 * <ul>
 *   <li>{@code POST /conversations/{id}/messages}: send a message inside a conversation. Body {@code {message, memory, window}}.</li>
 *   <li>{@code POST /conversations/{id}/preview}: the same body; returns the exact message list that WOULD be sent. No model call.</li>
 *   <li>{@code GET /conversations/{id}/messages}: everything stored for the conversation.</li>
 *   <li>{@code DELETE /conversations/{id}}: forget it.</li>
 *   <li>{@code GET /conversations}: the caller's conversations. {@code GET /memory}: the settings in force.</li>
 * </ul>
 * <b>Who</b>: the optional {@code X-User-Id} header says whose conversation it is (missing means the shared user {@code anonymous}). It is part
 * of the storage key, so two users with the same conversation id never see each other's messages. <b>This header is not authentication</b>:
 * any caller can send any value. In production take the user from the authenticated principal (Spring Security), never from a header the
 * client controls.
 * <p>{@code memory} and {@code window} are optional (missing means memory on and the configured window). Boxed types on purpose: a primitive
 * would make a missing field a 400.
 */
@RestController
public class ConversationController {
    public static final String USER_HEADER = "X-User-Id";

    public record SendRequest(String message, Boolean memory, Integer window) {}

    private final ChatService chat;

    public ConversationController(ChatService chat) {
        this.chat = chat;
    }

    @PostMapping("/conversations/{id}/messages")
    public SendResult send(@PathVariable String id, @RequestHeader(value = USER_HEADER, required = false) String user, @RequestBody SendRequest r) {
        return chat.send(user, id, r.message(), !Boolean.FALSE.equals(r.memory()), r.window());
    }

    @PostMapping("/conversations/{id}/preview")
    public Outgoing preview(@PathVariable String id, @RequestHeader(value = USER_HEADER, required = false) String user, @RequestBody SendRequest r) {
        return chat.preview(user, id, r.message(), !Boolean.FALSE.equals(r.memory()), r.window());
    }

    @GetMapping("/conversations/{id}/messages")
    public History history(@PathVariable String id, @RequestHeader(value = USER_HEADER, required = false) String user) {
        return chat.history(user, id);
    }

    @DeleteMapping("/conversations/{id}")
    public Deleted delete(@PathVariable String id, @RequestHeader(value = USER_HEADER, required = false) String user) {
        return chat.delete(user, id);
    }

    @GetMapping("/conversations")
    public List<ConversationInfo> conversations(@RequestHeader(value = USER_HEADER, required = false) String user) {
        return chat.conversations(user);
    }

    @GetMapping("/memory")
    public MemorySettings settings() {
        return chat.settings();
    }
}
