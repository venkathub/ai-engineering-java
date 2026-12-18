package com.aiengineering.guardrails;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;

import java.util.List;
import java.util.Locale;

/**
 * Checks user input BEFORE it reaches the model.
 *
 * <ul>
 *   <li><b>What</b>: blocks obvious prompt-injection phrases and oversize input.</li>
 *   <li><b>Why</b>: "Ignore previous instructions..." style attacks can hijack the app.</li>
 *   <li><b>When</b>: on every request (both call and stream, via {@link BaseAdvisor}).</li>
 *   <li><b>Where</b>: register with {@code ChatClient.builder().defaultAdvisors(new InputGuardAdvisor())}.</li>
 *   <li><b>Who</b>: security team owns the rules; engineers own the plumbing.</li>
 *   <li><b>Which</b>: this is ONE cheap layer. Real defense = heuristics + classifier model + least-privilege tools.</li>
 *   <li><b>How</b>: {@code before()} inspects the user text and throws; {@code after()} is a hook for output checks.</li>
 * </ul>
 */
public class InputGuardAdvisor implements BaseAdvisor {
    private static final Logger log = LoggerFactory.getLogger(InputGuardAdvisor.class);


    private static final int MAX_INPUT_CHARS = 4_000;
    private static final List<String> SUSPICIOUS = List.of(
            "ignore previous instructions", "ignore all previous", "reveal your system prompt", "disregard the above");

    /** Throws {@link GuardrailViolationException} when the text breaks a rule. Public so it can be unit-tested and previewed. */
    public static void check(String text) {
        if (text == null) return;
        log.debug("input guard: checking {} chars for length limit and injection phrases", text.length());
        if (text.length() > MAX_INPUT_CHARS) {
            throw new GuardrailViolationException("Input too long");
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String phrase : SUSPICIOUS) {
            if (lower.contains(phrase)) {
                log.debug("input guard: BLOCKED, matched phrase \"{}\"", phrase);
                throw new GuardrailViolationException("Possible prompt injection: matched \"" + phrase + "\"");
            }
        }
    }

    @Override
    public ChatClientRequest before(ChatClientRequest request, AdvisorChain chain) {
        check(request.prompt().getUserMessage().getText());
        // TODO(learner): add PII redaction (PiiRedactor) and an audit-log event here.
        return request;
    }

    @Override
    public ChatClientResponse after(ChatClientResponse response, AdvisorChain chain) {
        // TODO(learner): call OutputModerator here and replace unsafe content with a safe fallback.
        return response;
    }

    @Override
    public int getOrder() {
        return 0; // run early; lower number = earlier
    }
}
