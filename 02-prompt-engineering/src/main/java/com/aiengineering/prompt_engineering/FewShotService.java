package com.aiengineering.prompt_engineering;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Few-shot prompting: teach the model by example inside the prompt.
 *
 * <ul>
 *   <li><b>What</b>: include input->output examples before the real input.</li>
 *   <li><b>Why</b>: improves format-following and classification accuracy without fine-tuning.</li>
 *   <li><b>When</b>: when zero-shot output is inconsistent (ticket classification, tone, JSON shape).</li>
 *   <li><b>Where</b>: examples as prior user/assistant message pairs.</li>
 *   <li><b>Who</b>: domain experts supply realistic examples; engineers keep them in resource files (TODO(learner): move these out of code).</li>
 *   <li><b>Which</b>: choose diverse, representative examples; avoid leaking sensitive data.</li>
 *   <li><b>How</b>: a list of Message objects (UserMessage/AssistantMessage) then the real question.</li>
 * </ul>
 */
@Service
public class FewShotService {
    private static final Logger log = LoggerFactory.getLogger(FewShotService.class);


    private static final String[][] EXAMPLES = {
            {"I was charged twice for my subscription", "BILLING"},
            {"The app crashes when I open settings", "TECHNICAL"},
            {"Do you have a store in Chennai?", "OTHER"}
    };

    private final ChatClient chatClient;

    public FewShotService(ChatClient.Builder builder) {
        this.chatClient = builder
                .defaultSystem("Classify the support ticket as exactly one of: BILLING, TECHNICAL, OTHER. Reply with the label only.")
                .build();
    }

    public String classifyTicket(String ticketText, boolean useExamples) {
        List<Message> messages = new ArrayList<>();
        if (useExamples) {
            for (String[] ex : EXAMPLES) {
                messages.add(new UserMessage(ex[0]));
                messages.add(new AssistantMessage(ex[1]));
            }
        }
        log.debug("few-shot classify: useExamples={} -> {} message(s) sent (examples are fake prior turns)", useExamples, messages.size() + 1);
        messages.add(new UserMessage(ticketText));
        return chatClient.prompt().messages(messages).call().content();
    }
}
