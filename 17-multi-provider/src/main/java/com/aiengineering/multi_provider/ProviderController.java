package com.aiengineering.multi_provider;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Provider-agnostic endpoints.
 *
 * <ul>
 *   <li><b>What</b>: /provider shows which ChatModel implementation is active; /ask uses it.</li>
 *   <li><b>Why</b>: proves business code never names a provider.</li>
 *   <li><b>When</b>: switch profile, restart, compare answers/latency/cost.</li>
 *   <li><b>Where</b>: port 8097.</li>
 *   <li><b>Who</b>: platform team owns the profile-to-provider mapping.</li>
 *   <li><b>Which</b>: exactly one chat provider is active at a time via {@code spring.ai.model.chat}.</li>
 *   <li><b>How</b>: inject {@link ChatModel}/{@link ChatClient.Builder}; Spring AI auto-config picks the implementation.</li>
 * </ul>
 */
@RestController
public class ProviderController {
    private static final Logger log = LoggerFactory.getLogger(ProviderController.class);


    private final ChatModel chatModel;
    private final ChatClient chatClient;

    public ProviderController(ChatModel chatModel, ChatClient.Builder builder) {
        this.chatModel = chatModel;
        this.chatClient = builder.build();
    }

    @GetMapping("/provider")
    public String provider() {
        return chatModel.getClass().getSimpleName();
    }

    @GetMapping("/ask")
    public String ask(@RequestParam String q) {
        log.debug("provider-agnostic call; active implementation is {}", chatModel.getClass().getSimpleName());
        return chatClient.prompt().user(q).call().content();
    }
}
