package com.aiengineering.llm_fundamentals.api;

import com.aiengineering.llm_fundamentals.shared.RateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Guards the endpoints that call a paid model: an optional access key and a per-client rate limit.
 *
 * <ul>
 *   <li><b>What</b>: (1) if {@code lab.security.api-key} is set, every guarded request must send it in the {@code X-Lab-Key} header (401 otherwise);
 *       (2) each client may make at most {@code lab.security.rate-limit-per-minute} guarded requests a minute (429 plus {@code Retry-After} otherwise).</li>
 *   <li><b>Why</b>: endpoints such as {@code /lab/providers} spend real money. Input size caps stop one huge call; they do not stop a loop of small ones.</li>
 *   <li><b>When</b>: before the controller runs, so a refused request costs nothing.</li>
 *   <li><b>Where</b>: the API layer, because this is HTTP behaviour. Only {@code /chat} and {@code /lab/**} are guarded; the page itself,
 *       {@code /trace/**} and {@code /actuator/**} are not.</li>
 *   <li><b>Who</b>: a client is its remote address. {@code X-Forwarded-For} is deliberately NOT trusted, because any caller can forge it;
 *       behind a trusted proxy configure Spring's forward-headers support instead.</li>
 *   <li><b>Which</b>: defaults suit localhost learning (no key, 120 requests a minute). A real deployment should set a key, or better, put an
 *       API gateway and Spring Security in front. This filter is a safety net, not an identity system.</li>
 *   <li><b>How</b>: constant-time key comparison ({@link MessageDigest#isEqual}), a {@link RateLimiter}, and a small JSON error body.
 *       The submitted key is never logged.</li>
 * </ul>
 */
@Component
public class LabAccessFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(LabAccessFilter.class);
    static final String KEY_HEADER = "X-Lab-Key";

    private final byte[] expectedKey;
    private final RateLimiter limiter;

    public LabAccessFilter(@Value("${lab.security.api-key:}") String apiKey,
                           @Value("${lab.security.rate-limit-per-minute:120}") int perMinute) {
        this.expectedKey = apiKey == null || apiKey.isBlank() ? null : apiKey.getBytes(StandardCharsets.UTF_8);
        this.limiter = perMinute > 0 ? new RateLimiter(perMinute, 60_000) : null;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String p = request.getRequestURI();
        return !(p.equals("/chat") || p.startsWith("/chat/") || p.startsWith("/lab/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        if (expectedKey != null && !keyMatches(req.getHeader(KEY_HEADER))) {
            log.warn("refused {} {}: missing or wrong {}", req.getMethod(), req.getRequestURI(), KEY_HEADER);
            refuse(res, 401, "An access key is required. Send it in the " + KEY_HEADER + " header.", null);
            return;
        }
        if (limiter != null) {
            long waitMs = limiter.tryAcquire(req.getRemoteAddr());
            if (waitMs > 0) {
                long secs = (waitMs + 999) / 1000;
                log.warn("rate limit hit by {} on {}", req.getRemoteAddr(), req.getRequestURI());
                refuse(res, 429, "Too many requests. Try again in " + secs + " seconds.", String.valueOf(secs));
                return;
            }
        }
        chain.doFilter(req, res);
    }

    private boolean keyMatches(String given) {
        return given != null && MessageDigest.isEqual(expectedKey, given.getBytes(StandardCharsets.UTF_8));
    }

    private static void refuse(HttpServletResponse res, int status, String message, String retryAfterSeconds) throws IOException {
        res.setStatus(status);
        if (retryAfterSeconds != null) res.setHeader("Retry-After", retryAfterSeconds);
        res.setContentType("application/json");
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write("{\"error\":\"" + message.replace("\"", "'") + "\"}");
    }
}
