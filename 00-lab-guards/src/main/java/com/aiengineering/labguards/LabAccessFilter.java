package com.aiengineering.labguards;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * Guards the endpoints that call a paid model: an optional access key and a per-client rate limit.
 *
 * <ul>
 *   <li><b>What</b>: (1) if {@code lab.security.api-key} is set, every guarded request must send it in the {@code X-Lab-Key} header (401 otherwise);
 *       (2) each client may make at most {@code lab.security.rate-limit-per-minute} guarded requests a minute (429 plus {@code Retry-After} otherwise).</li>
 *   <li><b>Why</b>: endpoints such as {@code /summarize} spend real money. Input size caps stop one huge call; they do not stop a loop of small ones.</li>
 *   <li><b>When</b>: before the controller runs, so a refused request costs nothing.</li>
 *   <li><b>Which paths</b>: two modes, chosen by configuration.
 *       <ol><li>{@code lab.security.guarded-paths} set (module 01): ONLY those paths are guarded. An entry matches the path itself or anything below it
 *               ({@code /chat} matches {@code /chat} and {@code /chat/stream}; {@code /lab/} matches everything under {@code /lab/}).</li>
 *           <li>Not set (modules 02, 03): EVERY path is guarded except the page, static files, {@code /actuator}, {@code /trace/}, {@code /labkit/}
 *               and {@code lab.security.open-get-paths} (open for GET only, so reading is free and changing is guarded).</li></ol></li>
 *   <li><b>Who</b>: a client is its remote address. {@code X-Forwarded-For} is deliberately NOT trusted, because any caller can forge it;
 *       behind a trusted proxy configure Spring's forward-headers support instead.</li>
 *   <li><b>Which defaults</b>: suit localhost learning (no key, 120 requests a minute). A real deployment should set a key, or better, put an
 *       API gateway and Spring Security in front. This filter is a safety net, not an identity system.</li>
 *   <li><b>How</b>: constant-time key comparison ({@link MessageDigest#isEqual}), a {@link RateLimiter}, and a small JSON error body.
 *       The submitted key is never logged.</li>
 * </ul>
 */
public class LabAccessFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(LabAccessFilter.class);
    public static final String KEY_HEADER = "X-Lab-Key";

    private final byte[] expectedKey;
    private final RateLimiter limiter;
    private final List<String> guardedPaths;
    private final List<String> openGetPaths;

    public LabAccessFilter(String apiKey, int perMinute) {
        this(apiKey, perMinute, List.of(), List.of());
    }

    public LabAccessFilter(String apiKey, int perMinute, List<String> guardedPaths, List<String> openGetPaths) {
        this.expectedKey = apiKey == null || apiKey.isBlank() ? null : apiKey.getBytes(StandardCharsets.UTF_8);
        this.limiter = perMinute > 0 ? new RateLimiter(perMinute, 60_000) : null;
        this.guardedPaths = guardedPaths == null ? List.of() : List.copyOf(guardedPaths);
        this.openGetPaths = openGetPaths == null ? List.of() : List.copyOf(openGetPaths);
    }

    /** Builds the filter from {@code lab.security.*}; a comma-separated string or a YAML list both work for the two path lists. */
    public static LabAccessFilter fromEnvironment(Environment env) {
        return new LabAccessFilter(env.getProperty("lab.security.api-key", ""),
                env.getProperty("lab.security.rate-limit-per-minute", Integer.class, 120),
                list(env, "lab.security.guarded-paths"), list(env, "lab.security.open-get-paths"));
    }

    private static List<String> list(Environment env, String name) {
        String[] v = env.getProperty(name, String[].class, new String[0]);
        return java.util.Arrays.stream(v).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String p = request.getRequestURI();
        if (!guardedPaths.isEmpty()) return guardedPaths.stream().noneMatch(g -> matches(p, g));
        // Guard the API, not the page or the tooling: static files, health checks and the trace viewer stay open.
        if (p.equals("/") || p.endsWith(".html") || p.endsWith(".js") || p.endsWith(".css") || p.endsWith(".ico")
                || p.startsWith("/actuator") || p.startsWith("/trace/") || p.startsWith("/labkit/")) return true;
        return "GET".equals(request.getMethod()) && openGetPaths.stream().anyMatch(p::equals);
    }

    private static boolean matches(String path, String guarded) {
        return guarded.endsWith("/") ? path.startsWith(guarded) : path.equals(guarded) || path.startsWith(guarded + "/");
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
