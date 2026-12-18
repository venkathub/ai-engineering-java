package com.aiengineering.support_desk;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * HTTP API of the support desk.
 *
 * <ul>
 *   <li><b>What</b>: POST /api/chat {conversationId, message} -> {answer}.</li>
 *   <li><b>Why</b>: validated, thin transport layer.</li>
 *   <li><b>When</b>: called by the static chat page or any client.</li>
 *   <li><b>Where</b>: port 8098.</li>
 *   <li><b>Who</b>: learner TODO - add authentication (Spring Security) and rate limiting.</li>
 *   <li><b>Which</b>: input size is capped to bound token cost.</li>
 *   <li><b>How</b>: Bean Validation on the request record.</li>
 * </ul>
 */
@RestController
public class SupportController {
    private static final Logger log = LoggerFactory.getLogger(SupportController.class);


    public record ChatRequest(@NotBlank String conversationId, @NotBlank @Size(max = 2000) String message) {}

    private final SupportAssistantService service;

    public SupportController(SupportAssistantService service) {
        this.service = service;
    }

    @PostMapping("/api/chat")
    public ResponseEntity<Map<String, String>> chat(@Valid @RequestBody ChatRequest request) {
        log.debug("validated request: conversation={} message={} chars", request.conversationId(), request.message().length());
        return ResponseEntity.ok(Map.of("answer", service.answer(request.conversationId(), request.message())));
    }
}
