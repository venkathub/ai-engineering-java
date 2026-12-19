package com.aiengineering.llm_fundamentals.api;

import com.aiengineering.llm_fundamentals.application.ChatService;
import com.aiengineering.llm.chat.StreamChunk;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

/**
 * The chat endpoints.
 *
 * <ul>
 *   <li><b>What</b>: {@code GET /chat?q=} waits for the full answer; {@code GET /chat/stream?q=} delivers the same answer as
 *       Server-Sent Events (SSE).</li>
 *   <li><b>Why</b>: LLMs take seconds to finish; streaming makes UIs feel instant and avoids request timeouts.</li>
 *   <li><b>How</b>: every text piece is an unnamed SSE event; one final event named {@code usage} carries the provider's real
 *       token counts as JSON ({@code {"in":14,"out":57}}). A piece is a network chunk, NOT a token.</li>
 *   <li><b>Who</b>: this class only translates HTTP; the work is in {@link ChatService}.</li>
 * </ul>
 */
@RestController
public class ChatController {
    private final ChatService chat;

    public ChatController(ChatService chat) {
        this.chat = chat;
    }

    @GetMapping("/chat")
    public String chat(@RequestParam String q) {
        return chat.ask(q);
    }

    @GetMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> stream(@RequestParam String q) {
        return chat.stream(q).map(ChatController::toEvent);
    }

    static ServerSentEvent<String> toEvent(StreamChunk chunk) {
        return switch (chunk) {
            case StreamChunk.Text t -> ServerSentEvent.<String>builder(t.text()).build();
            case StreamChunk.Usage u -> ServerSentEvent.<String>builder("{\"in\":" + u.in() + ",\"out\":" + u.out() + "}").event("usage").build();
            // Only sent when a request carries a schema (module 03); module 01 never does, but the switch must stay exhaustive.
            case StreamChunk.Stop s -> ServerSentEvent.<String>builder(String.valueOf(s.reason())).event("stop").build();
        };
    }
}
