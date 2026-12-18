package com.aiengineering.structured_output;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

/**
 * Extracts {@link InvoiceData} from raw invoice text.
 *
 * <ul>
 *   <li><b>What</b>: unstructured text in, typed object out.</li>
 *   <li><b>Why</b>: replaces brittle regex/OCR rules with a model that tolerates layout variety.</li>
 *   <li><b>When</b>: document intake pipelines (finance, insurance, HR).</li>
 *   <li><b>Where</b>: service layer called by a controller or message listener.</li>
 *   <li><b>Who</b>: finance automation team consumes it.</li>
 *   <li><b>Which</b>: pair with {@link OutputValidator}; LLM output is untrusted input.</li>
 *   <li><b>How</b>: {@code .call().entity(InvoiceData.class)}; TODO(learner): on validation failure retry once, sending the violations back.</li>
 * </ul>
 */
@Service
public class InvoiceExtractor {
    private static final Logger log = LoggerFactory.getLogger(InvoiceExtractor.class);


    private final ChatClient chatClient;

    public InvoiceExtractor(ChatClient.Builder builder) {
        this.chatClient = builder
                .defaultSystem("Extract invoice fields from the user's text. Use ISO currency codes. Do not invent values; use empty string/0 when absent.")
                .build();
    }

    public InvoiceData extract(String invoiceText) {
        log.debug("structured output: Spring AI appends a JSON schema of InvoiceData to the prompt, then parses the reply into the record");
        return chatClient.prompt().user(invoiceText).call().entity(InvoiceData.class);
    }
}
