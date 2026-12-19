package com.aiengineering.llm_fundamentals.api;

import com.aiengineering.llm_fundamentals.application.ConversationService;
import com.aiengineering.llm_fundamentals.application.ProviderComparisonService;
import com.aiengineering.llm_fundamentals.domain.model.ConversationReport;
import com.aiengineering.llm_fundamentals.domain.model.ConversationRequest;
import com.aiengineering.llm_fundamentals.domain.model.ProviderResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Roles, max-tokens and providers: {@code POST /lab/chat} and {@code GET /lab/providers?q=}. */
@RestController
public class ConversationController {
    private final ConversationService conversation;
    private final ProviderComparisonService comparison;

    public ConversationController(ConversationService conversation, ProviderComparisonService comparison) {
        this.conversation = conversation;
        this.comparison = comparison;
    }

    /** The conversation YOU assemble (system, user/assistant turns, optional maxTokens). */
    @PostMapping("/lab/chat")
    public ConversationReport chat(@RequestBody ConversationRequest req) {
        return conversation.run(req);
    }

    /** One provider's answer as Server-Sent Events: same event shape as {@code /chat/stream} (text pieces, then a {@code usage} event). */
    @GetMapping(value = "/lab/provider-stream", produces = org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE)
    public reactor.core.publisher.Flux<org.springframework.http.codec.ServerSentEvent<String>> providerStream(
            @RequestParam String q, @RequestParam(defaultValue = "openai") String provider) {
        return comparison.stream(provider, q).map(ChatController::toEvent);
    }

    /** Same prompt to every registered provider. */
    @GetMapping("/lab/providers")
    public List<ProviderResult> providers(@RequestParam String q) {
        return comparison.compare(q);
    }
}
