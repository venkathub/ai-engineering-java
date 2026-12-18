package com.aiengineering.multimodal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;

import java.util.Set;

/**
 * Validates uploads BEFORE they are sent to a third-party model.
 *
 * <ul>
 *   <li><b>What</b>: allow-list of MIME types and a size cap.</li>
 *   <li><b>Why</b>: uploads are untrusted input and cost tokens; unlimited images = unlimited bill and abuse.</li>
 *   <li><b>When</b>: first thing in the controller.</li>
 *   <li><b>Where</b>: also set {@code spring.servlet.multipart.max-file-size} (see application.yml).</li>
 *   <li><b>Who</b>: security + finance choose limits.</li>
 *   <li><b>Which</b>: check magic bytes, not just the client-supplied content type (learner TODO).</li>
 *   <li><b>How</b>: returns the parsed {@link MimeType} or throws.</li>
 * </ul>
 */
@Component
public class ImageUploadPolicy {
    private static final Logger log = LoggerFactory.getLogger(ImageUploadPolicy.class);


    private static final Set<MimeType> ALLOWED = Set.of(MimeTypeUtils.IMAGE_PNG, MimeTypeUtils.IMAGE_JPEG, MimeTypeUtils.IMAGE_GIF);
    private static final long MAX_BYTES = 5L * 1024 * 1024;

    public MimeType validate(String contentType, long sizeBytes) {
        log.debug("upload policy: type={} size={} (allow-list png/jpeg/gif, max 5MB)", contentType, sizeBytes);
        if (contentType == null) throw new IllegalArgumentException("Missing content type");
        MimeType type = MimeType.valueOf(contentType);
        if (!ALLOWED.contains(type)) throw new IllegalArgumentException("Unsupported image type: " + type);
        if (sizeBytes > MAX_BYTES) throw new IllegalArgumentException("Image too large");
        return type;
    }
}
