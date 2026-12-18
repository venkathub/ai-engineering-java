package com.aiengineering.guardrails;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Playground for the guardrail layers.
 *
 * <ul>
 *   <li><b>What</b>: /guard/check (free, no LLM), /moderate (free), /chat (guarded LLM call).</li>
 *   <li><b>Why</b>: you can probe each defence on its own, then see them combined.</li>
 *   <li><b>Which</b>: layers - injection check (advisor), PII redaction (before sending), output moderation (after).</li>
 *   <li><b>How</b>: violations become HTTP 422 with a reason; real systems also write an audit event.</li>
 * </ul>
 */
@RestController
public class GuardrailController {
    private static final Logger log = LoggerFactory.getLogger(GuardrailController.class);


    public record TextRequest(String text) {}
    public record ChatRequest(String message) {}

    private static final String FALLBACK = "Sorry, I can't share that.";

    private final PiiRedactor redactor;
    private final OutputModerator moderator;
    private final ChatClient chatClient;

    public GuardrailController(PiiRedactor redactor, OutputModerator moderator, ChatClient.Builder builder) {
        this.redactor = redactor;
        this.moderator = moderator;
        this.chatClient = builder.defaultAdvisors(new InputGuardAdvisor()).build();
    }

    @PostMapping("/guard/check")
    public Map<String, Object> check(@RequestBody TextRequest r) {
        String verdict = "ok";
        try { InputGuardAdvisor.check(r.text()); } catch (GuardrailViolationException e) { verdict = e.getMessage(); }
        return Map.of("inputVerdict", verdict, "redacted", redactor.redact(r.text()));
    }

    @PostMapping("/moderate")
    public Map<String, Object> moderate(@RequestBody TextRequest r) { return Map.of("safe", moderator.isSafe(r.text())); }

    @PostMapping("/chat")
    public Map<String, String> chat(@RequestBody ChatRequest r) {
        String redacted = redactor.redact(r.message());           // PII never leaves your boundary
        log.debug("guardrails: original has {} chars, redacted text sent to the model: \"{}\"", r.message().length(), redacted);
        String answer = chatClient.prompt().user(redacted).call().content(); // advisor checks injection first
        boolean safe = moderator.isSafe(answer);
        log.debug("guardrails: output moderation verdict safe={}", safe);
        return Map.of("sentToModel", redacted, "answer", safe ? answer : FALLBACK);
    }

    @ExceptionHandler(GuardrailViolationException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public Map<String, String> blocked(GuardrailViolationException e) { return Map.of("blocked", e.getMessage()); }
}
