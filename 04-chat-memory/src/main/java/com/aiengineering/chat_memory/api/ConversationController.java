package com.aiengineering.chat_memory.api;

import com.aiengineering.chat_memory.application.ChatService;
import com.aiengineering.chat_memory.domain.model.Comparison;
import com.aiengineering.chat_memory.domain.model.ConversationInfo;
import com.aiengineering.chat_memory.domain.model.Deleted;
import com.aiengineering.chat_memory.domain.model.History;
import com.aiengineering.chat_memory.domain.model.MemorySettings;
import com.aiengineering.chat_memory.domain.model.Outgoing;
import com.aiengineering.chat_memory.domain.model.SendResult;
import com.aiengineering.chat_memory.domain.model.TurnEvent;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

/**
 * Multi-turn chat over HTTP. Only the two {@code .../messages} POSTs call the model; everything else is free.
 * <ul>
 *   <li>{@code POST /conversations/{id}/messages}: send a message inside a conversation. Body {@code {message, memory, strategy, window, budget}}.</li>
 *   <li>{@code POST /conversations/{id}/messages/stream}: the same turn as server-sent events.</li>
 *   <li>{@code POST /conversations/{id}/preview}: the same body; returns the exact message list that WOULD be sent. No model call.</li>
 *   <li>{@code POST /conversations/{id}/compare}: that message under every strategy, side by side. No model call.</li>
 *   <li>{@code GET /conversations/{id}/messages}: everything stored for the conversation.</li>
 *   <li>{@code DELETE /conversations/{id}}: forget it.</li>
 *   <li>{@code GET /conversations}: the caller's conversations. {@code GET /memory}: the settings in force.</li>
 * </ul>
 * <b>Who</b>: the optional {@code X-User-Id} header says whose conversation it is (missing means the shared user {@code anonymous}). It is part
 * of the storage key, so two users with the same conversation id never see each other's messages. <b>This header is not authentication</b>:
 * any caller can send any value. In production take the user from the authenticated principal (Spring Security), never from a header the
 * client controls.
 * <p>Only {@code message} is required. {@code memory} (default true), {@code strategy} ({@code window} default, {@code tokens},
 * {@code summary}, {@code springai}), {@code window} (messages) and {@code budget} (tokens) are optional. Boxed types on purpose: a
 * primitive would make a missing field a 400.
 */
@RestController
public class ConversationController {
    public static final String USER_HEADER = "X-User-Id";

    public record SendRequest(String message, Boolean memory, String strategy, Integer window, Integer budget) {}

    private final ChatService chat;

    public ConversationController(ChatService chat) {
        this.chat = chat;
    }

    @PostMapping("/conversations/{id}/messages")
    public SendResult send(@PathVariable String id, @RequestHeader(value = USER_HEADER, required = false) String user, @RequestBody SendRequest r) {
        return chat.send(user, id, r.message(), r.memory(), r.strategy(), r.window(), r.budget());
    }

    /**
     * The same turn, streamed as server-sent events: many {@code delta} ({@code {"text": ...}}), then one {@code result} (the same fields as
     * the blocking answer; the turn has been saved) or one {@code problem} ({@code {"message": ...}}; nothing was saved). A bad request is a
     * plain 400 before any event is sent.
     */
    @PostMapping(value = "/conversations/{id}/messages/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<Object>> stream(@PathVariable String id, @RequestHeader(value = USER_HEADER, required = false) String user,
                                                @RequestBody SendRequest r) {
        return chat.stream(user, id, r.message(), r.memory(), r.strategy(), r.window(), r.budget()).map(e -> switch (e) {
            case TurnEvent.Delta d -> sse("delta", Map.of("text", d.text()));
            case TurnEvent.Result x -> sse("result", x.result());
            case TurnEvent.Problem p -> sse("problem", Map.of("message", p.message()));
        });
    }

    private static ServerSentEvent<Object> sse(String name, Object data) {
        return ServerSentEvent.builder(data).event(name).build();
    }

    @PostMapping("/conversations/{id}/preview")
    public Outgoing preview(@PathVariable String id, @RequestHeader(value = USER_HEADER, required = false) String user, @RequestBody SendRequest r) {
        return chat.preview(user, id, r.message(), r.memory(), r.strategy(), r.window(), r.budget());
    }

    /** Free: the same message under every strategy, with what each would send and an estimate of what it would cost. */
    @PostMapping("/conversations/{id}/compare")
    public Comparison compare(@PathVariable String id, @RequestHeader(value = USER_HEADER, required = false) String user, @RequestBody SendRequest r) {
        return chat.compare(user, id, r.message(), r.window(), r.budget());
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
