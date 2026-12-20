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
 *           <li>Not set (modules 02 to 04): EVERY path is guarded except the page and its static files (GET and HEAD only), {@code /actuator},
 *               {@code /trace/} and {@code lab.security.open-get-paths} (open for GET only, so reading is free and changing is guarded).</li></ol></li>
 *   <li><b>What counts as a static file</b>: a GET or HEAD for a name ending in {@code .html}, {@code .js}, {@code .css} or {@code .ico} that sits either
 *       directly under the root ({@code /index.html}, {@code /favicon.ico}) or directly inside a shared kit folder ({@code /labkit/lab.js},
 *       {@code /llmkit/engine-picker.js}). That is where the modules really keep them: each module's {@code static/} holds only {@code index.html},
 *       {@code 00-trace-logging} serves {@code /labkit/} and {@code 00-llm-engines} serves {@code /llmkit/}.
 *       The suffix alone is NOT enough. It used to be, for any method and any depth, and then {@code DELETE /conversations/x.js} needed no key,
 *       because the last segment of an API path can be a name the caller chooses.
 *       This rule was chosen over a fixed list of file names so a module can add {@code /app.js} beside its page without changing this library.
 *       The price: never map a controller to a root-level GET path that ends in a caller-chosen name (such as {@code GET /{name}}); such a path
 *       would be open when the name ends in one of the four suffixes.</li>
 *   <li><b>Only a plain path can be open</b>: the decision is made on the raw request URI, but Spring MVC matches controllers after dropping
 *       {@code ;path-parameters}, so {@code /memory;.js} reaches the {@code /memory} controller while its text ends in {@code .js}.
 *       A URI with anything but letters, digits, {@code . _ ~ -} and single slashes, or with a segment that starts with a dot
 *       ({@code ;}, {@code %}, {@code //}, {@code ..}), is therefore always guarded, in both modes.</li>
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

    private static final List<String> STATIC_SUFFIXES = List.of(".html", ".js", ".css", ".ico");
    private static final List<String> STATIC_FOLDERS = List.of("/labkit/", "/llmkit/");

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
        // Fail closed: a URI that Spring MVC may read differently from its raw text (";x", "%2e", "//", "..") is never open.
        if (!isPlainPath(p)) return false;
        if (!guardedPaths.isEmpty()) return guardedPaths.stream().noneMatch(g -> matches(p, g));
        // Guard the API, not the page or the tooling: health checks and the trace viewer stay open.
        if (matches(p, "/actuator") || p.startsWith("/trace/")) return true;
        String method = request.getMethod();
        if ("GET".equals(method)) return p.equals("/") || isStaticFile(p) || openGetPaths.contains(p);
        return "HEAD".equals(method) && (p.equals("/") || isStaticFile(p));
    }

    /**
     * Segments of letters, digits and {@code . _ ~ -} that do not start with a dot, joined by single slashes.
     * A loop, not a regular expression: a pattern with a repeated group can overflow the stack on a very long URI.
     */
    static boolean isPlainPath(String path) {
        if (path.isEmpty() || path.charAt(0) != '/') return false;
        for (int i = 1; i < path.length(); i++) {
            char c = path.charAt(i);
            char before = path.charAt(i - 1);
            boolean letterOrDigit = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
            if (letterOrDigit || c == '_' || c == '~' || c == '-') continue;
            if ((c == '.' || c == '/') && before != '/') continue;
            return false;
        }
        return true;
    }

    /** A static-file suffix on a name directly under the root or directly inside a shared kit folder; deeper paths belong to the API. */
    private static boolean isStaticFile(String path) {
        int lastSlash = path.lastIndexOf('/');
        String folder = path.substring(0, lastSlash + 1);
        String name = path.substring(lastSlash + 1);
        return (folder.equals("/") || STATIC_FOLDERS.contains(folder)) && STATIC_SUFFIXES.stream().anyMatch(name::endsWith);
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
