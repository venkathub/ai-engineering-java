package com.aiengineering.multimodal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * Describe an uploaded image.
 *
 * <ul>
 *   <li><b>What</b>: POST /describe (multipart "image", optional "question").</li>
 *   <li><b>Why</b>: smallest end-to-end multimodal example.</li>
 *   <li><b>When</b>: any "look at this picture" feature.</li>
 *   <li><b>Where</b>: port 8096.</li>
 *   <li><b>Who</b>: authenticate callers in production.</li>
 *   <li><b>Which</b>: pair with {@link ImageUploadPolicy}; learner stretch = structured output (module 03) for invoices/receipts.</li>
 *   <li><b>How</b>: attach the bytes as media on the user message.</li>
 * </ul>
 */
@RestController
public class VisionController {
    private static final Logger log = LoggerFactory.getLogger(VisionController.class);


    private final ChatClient chatClient;
    private final ImageUploadPolicy policy;

    public VisionController(ChatClient.Builder builder, ImageUploadPolicy policy) {
        this.chatClient = builder.build();
        this.policy = policy;
    }

    @PostMapping(value = "/describe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public String describe(@RequestParam("image") MultipartFile image,
                           @RequestParam(defaultValue = "Describe this image.") String question) throws IOException {
        log.debug("vision: received file name={} contentType={} size={} bytes", image.getOriginalFilename(), image.getContentType(), image.getSize());
        var mime = policy.validate(image.getContentType(), image.getSize());
        log.debug("vision: upload passed validation; attaching image as media on the user message");
        var resource = new ByteArrayResource(image.getBytes());
        return chatClient.prompt()
                .user(u -> u.text(question).media(mime, resource))
                .call()
                .content();
    }

    /** Bad uploads are the client's fault: answer 400, not 500. */
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public String badUpload(IllegalArgumentException e) {
        return e.getMessage();
    }

    /** The provider itself refused the request (e.g. image too small/corrupt): say so with 502, not an opaque 500. */
    @ExceptionHandler(RuntimeException.class)
    @ResponseStatus(HttpStatus.BAD_GATEWAY)
    public String upstream(RuntimeException e) {
        String msg = String.valueOf(e.getMessage());
        return "Model provider rejected the request: " + (msg.length() > 300 ? msg.substring(0, 300) + "..." : msg);
    }
}
