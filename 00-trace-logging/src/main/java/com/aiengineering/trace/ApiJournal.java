package com.aiengineering.trace;

import com.aiengineering.providers.ProviderCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Writes ONE entry per API call into its own log file: the end-to-end story of that call.
 *
 * <ul>
 *   <li><b>What</b>: a readable block: the status and true duration, a {@code time} line (api wait, library work, your code and, on the
 *       first call to a provider, cold start), the request and response bodies, and a {@code flow} table (start, took, {@code [module/package]},
 *       call) of every traced method and every step inside (model call, tool call, HTTP call ...) with timings and token counts.
 *       See {@link #timeLine} and {@code simpleFlow}.</li>
 *   <li><b>Why</b>: the console mixes every request together and scrolls away. This file keeps one complete record per call,
 *       so you can open it after the fact and read a call from start to end.</li>
 *   <li><b>When</b>: when a call is finished. A streamed reply is written when the stream really ends, not when the controller returns.</li>
 *   <li><b>Where</b>: logger {@code api.journal}, routed by this library's {@code logback-spring.xml} to
 *       {@code logs/api-journal-<app name>.log} (rolls daily and at 10 MB). It is NOT printed on the console.</li>
 *   <li><b>Who</b>: written by {@link RequestTraceFilter}; read by you (search a trace id from the {@code X-Trace-Id} header).</li>
 *   <li><b>Which</b>: secrets are replaced by {@code [REDACTED]}, bodies are capped, new lines are escaped so user text can never
 *       fake a second entry, and prompt text is left out unless {@code lab.journal.include-prompt-text=true}.</li>
 *   <li><b>How</b>: {@link #format} is a pure function (easy to test); {@link #write} only sends its result to the logger.</li>
 * </ul>
 * Production note: bodies can contain personal data. Keep the file private, set a short retention, or switch it off with
 * {@code lab.journal.enabled=false}.
 */
final class ApiJournal {

    /** The dedicated logger. The name is also used in logback-spring.xml. */
    static final String LOGGER_NAME = "api.journal";
    private static final Logger LOG = LoggerFactory.getLogger(LOGGER_NAME);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneId.systemDefault());

    /** Switches read from application.yml ({@code lab.journal.*}). */
    record Settings(boolean enabled, int maxBodyChars, boolean includePromptText, boolean detailed) {
        /** "simple" (default): a short story per call for learners. "detailed": every attribute of every step. */
        static Settings defaults() { return new Settings(true, 4000, false, false); }
    }

    /** Everything known about one finished call. Bodies are the captured (possibly cut) bytes. */
    record Call(String traceId, Instant at, String method, String path, String query, String client,
                int status, long durationMs, boolean streamed, String error,
                String requestType, byte[] requestBody, long requestBytes,
                String responseType, byte[] responseBody, long responseBytes, String engine) {
        /** A call recorded by an app that has no engine switch. */
        Call(String traceId, Instant at, String method, String path, String query, String client,
             int status, long durationMs, boolean streamed, String error,
             String requestType, byte[] requestBody, long requestBytes,
             String responseType, byte[] responseBody, long responseBytes) {
            this(traceId, at, method, path, query, client, status, durationMs, streamed, error,
                    requestType, requestBody, requestBytes, responseType, responseBody, responseBytes, null);
        }
    }

    private final Settings settings;

    /** Hosts whose first model call this journal has already seen. The first call to a host carries one-time Java warm-up. */
    private final Set<String> seenHosts = ConcurrentHashMap.newKeySet();

    ApiJournal(Settings settings) { this.settings = settings; }

    boolean enabled() { return settings.enabled() && LOG.isInfoEnabled(); }

    /** Never throws: a logging problem must not break the API call. */
    void write(Call call, TraceStore.TraceDto trace) {
        if (!enabled()) return;
        try {
            LOG.info(format(call, trace, settings, seenHosts::add) + "\n"); // the extra line break leaves one blank line between entries
        } catch (RuntimeException e) {
            LoggerFactory.getLogger("trace.http").warn("api journal entry failed for trace {}: {}", call.traceId(), e.toString());
        }
    }

    // ---- formatting (pure) --------------------------------------------------------------------

    static String format(Call c, TraceStore.TraceDto trace, Settings s) {
        return format(c, trace, s, host -> false);
    }

    /** {@code firstUse.test(host)} must return true only the first time a host is seen (it is asked once per model call). */
    static String format(Call c, TraceStore.TraceDto trace, Settings s, Predicate<String> firstUse) {
        return s.detailed() ? formatDetailed(c, trace, s) : formatSimple(c, trace, s, firstUse);
    }

    // ---- simple style: the story of one call, in plain words ----------------------------------

    private static final int SIMPLE_TEXT = 300;

    static String formatSimple(Call c, TraceStore.TraceDto trace, Settings s, Predicate<String> firstUse) {
        int cap = Math.min(s.maxBodyChars(), SIMPLE_TEXT);
        StringBuilder b = new StringBuilder(384);
        b.append(">> ").append(line(c.method(), 10)).append(' ').append(line(c.path(), 120))
                .append("   ").append(c.status()).append(' ').append(statusWord(c.status()))
                .append("   ").append(human(c.durationMs()))
                .append(c.streamed() ? "   (streamed)" : "")
                .append("   trace ").append(line(c.traceId(), 64)).append('\n');
        Set<String> cold = coldHosts(trace, firstUse);          // asked ONCE per host: the time line and the phases row must agree
        Predicate<String> coldMark = new java.util.HashSet<>(cold)::remove;   // true once per cold host, for the phases row
        simpleField(b, "time", timeLine(c, trace, cold));
        String engine = selectedEngine(c.engine());
        if (engine != null) simpleField(b, "engine", engine);
        String asked = asked(c, cap);
        if (!asked.isEmpty()) simpleField(b, "asked", asked);
        if (trace != null && !trace.calls().isEmpty()) simpleFlow(b, trace, coldMark, c.streamed());
        else simpleSteps(b, trace, coldMark, c.streamed());
        boolean failed = c.status() >= 400 || c.error() != null;
        String answer = answered(c, cap);
        if (failed) simpleField(b, "failed", (answer.isEmpty() && c.error() == null ? "(no response body)" : answer) + (c.error() != null ? (answer.isEmpty() ? "" : "  ") + "[" + clean(c.error(), 200) + "]" : ""));
        else if (!answer.isEmpty()) simpleField(b, "answered", answer);
        return b.toString().stripTrailing();
    }

    /** One model step and the HTTP call inside it: the window the cold-start and phase numbers are measured in. */
    private record ModelHttp(long stepStart, long stepEnd, TraceStore.SpanDto http) {
        String host() { return http.attrs().getOrDefault("host", http.attrs().getOrDefault("client.name", http.attrs().getOrDefault("target.host", "?"))); }
        long prepare() { return Math.max(http.startMs() - stepStart, 0); }
        long finish() { return Math.max(stepEnd - (http.startMs() + Math.max(http.durationMs(), 0)), 0); }
    }

    private static List<ModelHttp> modelHttpCalls(TraceStore.TraceDto t) {
        List<ModelHttp> out = new ArrayList<>();
        if (t == null) return out;
        long stepStart = -1, stepEnd = -1;
        boolean model = false;
        for (TraceStore.SpanDto sp : t.spans()) {
            if (stepLine(sp, false, false) == null) continue;
            boolean http = sp.name().equals("okhttp.requests") || sp.name().equals("http.client.requests");
            long end = sp.startMs() + Math.max(sp.durationMs(), 0);
            boolean sub = http && stepStart >= 0 && sp.startMs() >= stepStart && end <= stepEnd + 5;
            if (sub) { if (model && sp.durationMs() >= 0) out.add(new ModelHttp(stepStart, stepEnd, sp)); }
            else { stepStart = sp.startMs(); stepEnd = end; model = sp.name().equals("gen_ai.client.operation"); }
        }
        return out;
    }

    /** Hosts this call reached for the first time since the app started. {@code firstUse} is asked once per host, in call order. */
    private static Set<String> coldHosts(TraceStore.TraceDto t, Predicate<String> firstUse) {
        Set<String> asked = new java.util.HashSet<>(), cold = new java.util.LinkedHashSet<>();
        for (ModelHttp m : modelHttpCalls(t)) if (asked.add(m.host()) && firstUse.test(m.host())) cold.add(m.host());
        return cold;
    }

    /**
     * Where the total time went, in one line:
     * {@code api wait} (HTTP calls to the provider), {@code library work} (inside a model / tool / search step but not waiting: the Spring AI or SDK
     * code building the request and reading the reply), {@code your code} (outside any step: your own methods) and, on the first call to a provider
     * since the app started, {@code cold start} (the one-time warm-up inside that call: class loading, lazy client set-up). Then how many calls ran.
     * The four parts add up to the total: overlapping steps are merged and cold start is taken out of library work.
     */
    static String timeLine(Call c, TraceStore.TraceDto t, Set<String> coldHosts) {
        long total = Math.max(c.durationMs(), 0);
        StringBuilder b = new StringBuilder("total ").append(human(total));
        int models = 0, https = 0, methods = t == null ? 0 : t.calls().size();
        long network = 0;
        List<long[]> steps = new ArrayList<>();
        if (t != null) {
            long stepStart = -1, stepEnd = -1;
            for (TraceStore.SpanDto sp : t.spans()) {
                if (stepLine(sp, false, false) == null) continue;
                boolean http = sp.name().equals("okhttp.requests") || sp.name().equals("http.client.requests");
                long end = sp.startMs() + Math.max(sp.durationMs(), 0);
                boolean sub = http && stepStart >= 0 && sp.startMs() >= stepStart && end <= stepEnd + 5;
                if (http) { network += Math.max(sp.durationMs(), 0); https++; }
                if (sub) continue;
                if (sp.name().equals("gen_ai.client.operation")) models++;
                steps.add(new long[]{sp.startMs(), end});
                stepStart = sp.startMs(); stepEnd = end;
            }
        }
        long coldMs = 0;
        Set<String> counted = new java.util.HashSet<>();
        for (ModelHttp m : modelHttpCalls(t)) if (coldHosts.contains(m.host()) && counted.add(m.host())) coldMs += m.prepare() + m.finish();
        long inSteps = unionMs(steps);
        coldMs = Math.min(coldMs, Math.max(inSteps - network, 0));
        long libraryWork = Math.max(inSteps - network - coldMs, 0);
        long yourCode = Math.max(total - inSteps, 0);
        if (total > 0 && !steps.isEmpty()) {
            b.append("   |   api wait ").append(human(network)).append(pct(network, total))
                    .append("   |   library work ").append(human(libraryWork)).append(pct(libraryWork, total))
                    .append("   |   your code ").append(human(yourCode)).append(pct(yourCode, total));
            if (!coldHosts.isEmpty()) b.append("   |   cold start ").append(human(coldMs))
                    .append(" (").append(Math.round(100.0 * coldMs / total)).append("%, first call to ").append(line(String.join(", ", coldHosts), 80)).append(")");
        }
        b.append("   |   ").append(count(models, "model call")).append(", ").append(count(https, "http call")).append(", ").append(count(methods, "method"));
        return b.toString();
    }

    static String timeLine(Call c, TraceStore.TraceDto t) { return timeLine(c, t, Set.of()); }

    /** {@code 1 method}, {@code 2 methods}, {@code 0 methods}. */
    private static String count(int n, String noun) { return n + " " + noun + (n == 1 ? "" : "s"); }

    private static String pct(long part, long total) { return total <= 0 ? "" : " (" + Math.round(100.0 * part / total) + "%)"; }

    /** Length of the union of [start, end] intervals (overlaps counted once). */
    private static long unionMs(List<long[]> iv) {
        List<long[]> sorted = new ArrayList<>(iv);
        sorted.sort(java.util.Comparator.comparingLong(x -> x[0]));
        long sum = 0, curS = -1, curE = -1;
        for (long[] x : sorted) {
            if (curE < 0 || x[0] > curE) { if (curE >= 0) sum += curE - curS; curS = x[0]; curE = x[1]; }
            else curE = Math.max(curE, x[1]);
        }
        return curE >= 0 ? sum + curE - curS : 0;
    }

    private static void simpleField(StringBuilder b, String name, String value) {
        b.append("   ").append(String.format("%-9s", name)).append(": ").append(value).append('\n');
    }

    private static final int COL_START = 10, COL_TOOK = 9;

    /**
     * The flow of one call as a left-aligned table: when it started (offset from the request), how long it took, which layer it belongs to,
     * then the call itself, indented by who-called-whom. YOUR methods and the model / search / tool / HTTP steps they caused share one
     * time order; a step is placed under the deepest method that was running when it began.
     */
    private static void simpleFlow(StringBuilder b, TraceStore.TraceDto t, Predicate<String> firstUse, boolean streamed) {
        record Node(long start, int rank, String took, String layer, int depth, String text) {}
        List<Node> nodes = new ArrayList<>();
        for (TraceStore.FrameDto f : t.calls()) {
            String text = shortType(f.type()) + "." + line(f.method(), 80)
                    + (f.returnedStream() ? "   (returned a stream: the real work continues after the method returns)" : "")
                    + (f.error() == null ? "" : "   FAILED: " + clean(f.error(), 160));
            nodes.add(new Node(f.startMs(), 0, f.durationMs() < 0 ? "running" : human(f.durationMs()), layer(f.type()), f.depth(), text));
        }
        long stepStart = -1, stepEnd = -1;
        int stepDepth = 0;
        boolean stepIsModel = false;
        for (TraceStore.SpanDto sp : t.spans()) {
            boolean http = sp.name().equals("okhttp.requests") || sp.name().equals("http.client.requests");
            long end = sp.startMs() + Math.max(sp.durationMs(), 0);
            boolean sub = http && stepStart >= 0 && sp.startMs() >= stepStart && end <= stepEnd + 5;
            String row = stepLine(sp, sub, false);
            if (row == null) continue;
            int depth;
            if (sub) {
                depth = stepDepth + 1;
                String phases = stepIsModel ? phasesRow(stepStart, stepEnd, sp, firstUse, streamed) : null;
                if (phases != null) nodes.add(new Node(sp.startMs(), 2, "", "", depth, phases));
            }
            else {
                depth = 0;
                for (TraceStore.FrameDto f : t.calls()) {
                    long fEnd = f.durationMs() < 0 ? Long.MAX_VALUE : f.startMs() + f.durationMs() + 1;
                    if (f.startMs() <= sp.startMs() + 1 && sp.startMs() <= fEnd) depth = Math.max(depth, f.depth() + 1);
                }
                stepStart = sp.startMs(); stepEnd = end; stepDepth = depth;
                stepIsModel = sp.name().equals("gen_ai.client.operation");
            }
            nodes.add(new Node(sp.startMs(), 1, sp.durationMs() < 0 ? "running" : human(sp.durationMs()), stepLayer(sp), depth, row));
        }
        nodes.sort(java.util.Comparator.comparingLong(Node::start).thenComparingInt(Node::rank));
        int layerW = nodes.stream().mapToInt(n -> n.layer().length()).max().orElse(0) + 2;   // as wide as the longest tag, so the call column stays aligned
        layerW = Math.max(layerW, "layer".length() + 2);
        simpleField(b, "flow", row(layerW, "start", "took", "layer", "call"));
        for (Node n : nodes) {
            String start = n.rank() == 2 ? "" : "+" + human(n.start());
            b.append("   ").append(" ".repeat(11)).append(row(layerW, start, n.took(), n.layer(), "  ".repeat(Math.min(n.depth(), 12)) + n.text())).append('\n');
        }
    }

    /** One table row: fixed-width columns, left aligned. */
    private static String row(int layerWidth, String start, String took, String layer, String call) {
        return String.format("%-" + COL_START + "s%-" + COL_TOOK + "s%-" + layerWidth + "s%s", start, took, layer, call);
    }

    /** The layer column for a model / search / tool / HTTP step (frames use {@link #layer}). */
    private static String stepLayer(TraceStore.SpanDto sp) {
        return switch (sp.name()) {
            case "gen_ai.client.operation" -> sp.attrs().get("gen_ai.system") == null ? "[model]" : "[model/" + line(sp.attrs().get("gen_ai.system"), 14) + "]";
            case "okhttp.requests", "http.client.requests" -> "[http]";
            case "spring.ai.tool" -> "[tool]";
            case "db.vector.client.operation" -> "[search]";
            default -> "[step]";
        };
    }

    private static String shortType(String fqcn) {
        String n = fqcn == null ? "" : fqcn.substring(fqcn.lastIndexOf('.') + 1);
        return line(n, 60);
    }

    /**
     * Where a class sits, as {@code [module/package]}: the module it lives in, then its package under that module.
     * {@code [llm-fundamentals/api]}, {@code [llm-fundamentals/infrastructure.openai]}, {@code [llm-engines/fallback]}, {@code [plain-llm/engine]}.
     * A class that sits directly in its module's root package gets just {@code [module]}.
     * The shared libraries have names of their own (the package {@code llm} is the module {@code llm-engines}).
     * A class from another code base (only possible when {@code lab.journal.code-packages} lists it) has no module of ours, so it shows its own
     * package, e.g. {@code [com.acme.billing]}: a blank would read as "unknown", this says exactly where it comes from.
     */
    private static String layer(String fqcn) {
        final String root = "com.aiengineering.";
        if (fqcn == null) return "";
        if (!fqcn.startsWith(root)) {
            int dot = fqcn.lastIndexOf('.');
            return "[" + (dot < 0 ? "default package" : line(fqcn.substring(0, dot), 40)) + "]";
        }
        String[] seg = fqcn.substring(root.length()).split("\\.");
        if (seg.length < 2) return "";                      // no module segment, just a class
        String module = switch (seg[0]) {
            case "llm" -> "llm-engines";
            case "plainllm" -> "plain-llm";
            case "sdkllm" -> "sdk-llm";
            default -> seg[0].replace('_', '-');
        };
        String pkg = String.join(".", java.util.Arrays.copyOfRange(seg, 1, seg.length - 1));   // everything between the module and the class
        return "[" + line(module, 30) + (pkg.isEmpty() ? "" : "/" + line(pkg, 40)) + "]";
    }

    private static void simpleSteps(StringBuilder b, TraceStore.TraceDto t, Predicate<String> firstUse, boolean streamed) {
        List<String> rows = new ArrayList<>();
        int n = 0;
        long stepStart = -1, stepEnd = -1;   // time window of the latest numbered step
        boolean stepIsModel = false;
        if (t != null) {
            for (TraceStore.SpanDto sp : t.spans()) {
                boolean http = sp.name().equals("okhttp.requests") || sp.name().equals("http.client.requests");
                // An HTTP call that happened inside a model/tool step is a sub-line of it (judged by time, because some
                // direct calls are not linked as child spans); a call made on its own (for example counting tokens) is a step.
                boolean sub = http && stepStart >= 0 && sp.startMs() >= stepStart && sp.startMs() + Math.max(sp.durationMs(), 0) <= stepEnd + 5;
                String row = stepLine(sp, sub);
                if (row == null) continue;
                rows.add(sub ? "   " + row : (++n) + ". " + row);
                if (sub && stepIsModel) {
                    String phases = phasesRow(stepStart, stepEnd, sp, firstUse, streamed);
                    if (phases != null) rows.add("   " + phases);
                }
                if (!sub) { stepStart = sp.startMs(); stepEnd = sp.startMs() + Math.max(sp.durationMs(), 0); stepIsModel = sp.name().equals("gen_ai.client.operation"); }
            }
        }
        if (rows.isEmpty()) {
            simpleField(b, "steps", "none (plain Java code: no model, search or tool was used)");
            return;
        }
        for (int i = 0; i < rows.size(); i++) {
            if (i == 0) simpleField(b, "steps", rows.get(i));
            else b.append("   ").append(" ".repeat(11)).append(rows.get(i)).append('\n');
        }
    }

    /**
     * Where the time of one model step went, split by the HTTP call inside it:
     * prepare = Java code before the request leaves, api wait = the HTTP call, finish = Java code after the reply arrives.
     * In a streamed call the HTTP step ends when the reply STARTS, so the last part is the stream being read: it is called "streaming".
     * Measured from the step and HTTP timestamps, so it needs no extra instrumentation. Network is not split further
     * (DNS, connect, TLS, server time): the provider client offers no hook for that (see docs/TRACING.md for a profiler recipe).
     */
    private static String phasesRow(long stepStart, long stepEnd, TraceStore.SpanDto http, Predicate<String> firstUse, boolean streamed) {
        if (http.durationMs() < 0 || stepEnd < stepStart) return null;
        long prepare = Math.max(http.startMs() - stepStart, 0);
        long finish = Math.max(stepEnd - (http.startMs() + http.durationMs()), 0);
        Map<String, String> a = http.attrs();
        String host = a.getOrDefault("host", a.getOrDefault("client.name", a.getOrDefault("target.host", "?")));
        String first = firstUse.test(host) ? "   (first call to " + line(host, 80) + " since the app started: includes one-time Java warm-up)" : "";
        return "phases   prepare " + human(prepare) + "  |  api wait " + human(http.durationMs()) + "  |  " + (streamed ? "streaming " : "finish ") + human(finish) + first;
    }

    /** One plain-words line for a step, or null for internal plumbing that would only confuse a learner. */
    /** Which implementation served a model call, as the lab's engine switch names it; null when the app has no switch (modules 04 and up). */
    private static String engineLabel(String engine, String provider) {
        if (engine == null || engine.isBlank()) return null;
        return switch (engine) {
            case "springai" -> "Spring AI";
            case "plain" -> "plain Java";
            case "sdk" -> ProviderCatalog.sdkLabel(provider);   // the official SDK is the vendor's own
            default -> line(engine, 20);
        };
    }

    /**
     * The engine selected when the call arrived, in words. It is the SETTING: a model step says which engine really served it
     * ("via ..."); calls with no model step (token counting, model list) use the app's direct HTTP client whatever is selected.
     */
    private static String selectedEngine(String engine) {
        if (engine == null || engine.isBlank()) return null;
        return switch (engine) {
            case "springai" -> "Spring AI (selected)";
            case "plain" -> "plain Java (selected)";
            case "sdk" -> "official SDK (selected)";
            default -> line(engine, 20) + " (selected)";
        };
    }

    private static String stepLine(TraceStore.SpanDto sp, boolean sub) { return stepLine(sp, sub, true); }

    /** {@code withTime=false} leaves the duration out: the flow table prints it in its own "took" column instead. */
    private static String stepLine(TraceStore.SpanDto sp, boolean sub, boolean withTime) {
        Map<String, String> a = sp.attrs();
        String time = sp.durationMs() < 0 ? "still running" : human(sp.durationMs());
        String tm = withTime ? "   " + time : "";
        String err = sp.error() == null ? "" : "   FAILED: " + clean(sp.error(), 160);
        switch (sp.name()) {
            case "gen_ai.client.operation" -> {
                boolean embed = "embedding".equals(a.get("gen_ai.operation.name")) || "embeddings".equals(a.get("gen_ai.operation.name"));
                StringBuilder r = new StringBuilder(embed ? "Embedding model " : provider(a) + " ").append(line(a.getOrDefault("gen_ai.request.model", "model"), 60));
                String engine = engineLabel(a.get("app.llm.engine"), a.get("gen_ai.system"));
                if (engine != null) r.append("   via ").append(engine);
                r.append(tm);
                String in = a.get("gen_ai.usage.input_tokens"), out = a.get("gen_ai.usage.output_tokens");
                if (in != null || out != null) r.append("   ").append(in == null ? "?" : line(in, 12)).append(" in").append(embed ? " tokens" : " / " + (out == null ? "?" : line(out, 12)) + " out tokens");
                String cacheRead = a.get("gen_ai.usage.cache_read.input_tokens"), cacheWrite = a.get("gen_ai.usage.cache_creation.input_tokens");
                boolean read = cacheRead != null && !cacheRead.equals("0"), wrote = cacheWrite != null && !cacheWrite.equals("0");
                if (read || wrote) {   // prompt caching: the input total above INCLUDES these, say how much of it was served from / stored in the cache
                    r.append("   (").append(read ? line(cacheRead, 12) + " read from cache" : "").append(read && wrote ? ", " : "").append(wrote ? line(cacheWrite, 12) + " written to cache" : "").append(")");
                }
                String fin = a.get("gen_ai.response.finish_reasons");
                if (fin != null && !fin.isBlank()) r.append("   ").append(line(fin.replaceAll("[\\[\\]\"]", "").toLowerCase(java.util.Locale.ROOT), 40));   // providers differ in case (STOP vs stop)
                return r.append(err).toString();
            }
            case "db.vector.client.operation" -> { return "Vector search" + (a.containsKey("db.system") ? " (" + line(a.get("db.system"), 30) + ")" : "") + tm + err; }
            case "spring.ai.tool" -> { return "Tool " + line(a.getOrDefault("spring.ai.tool.definition.name", "?"), 60) + tm + err; }
            case "okhttp.requests", "http.client.requests" -> {
                String host = a.getOrDefault("host", a.getOrDefault("client.name", a.getOrDefault("target.host", "?")));
                String status = "   HTTP " + line(a.getOrDefault("status", "?"), 6) + tm + err;
                if (sub) return "via " + line(host, 80) + status;
                String uri = a.get("uri"), method = a.get("method");
                return "HTTP call " + (method == null ? "" : line(method, 8) + " ") + line(host, 80) + (uri == null || uri.equals("none") ? "" : line(uri, 80)) + status;
            }
            case "spring.ai.advisor" -> {
                String name = a.getOrDefault("spring.ai.advisor.name", "");
                boolean plumbing = name.isBlank() || name.equals("call") || name.equals("stream") || name.equals("Tool Calling Advisor")
                        || name.equals("SimpleLoggerAdvisor") || name.equals("PromptCaptureAdvisor");
                return plumbing ? null : "Advisor " + line(name, 60) + tm + err;
            }
            case "spring.ai.chat.client" -> { return null; }   // wrapper around the model step; the model step says it better
            default -> { return line(sp.name(), 80) + tm + err; }
        }
    }

    private static String provider(Map<String, String> a) {
        String sys = a.get("gen_ai.system");
        if (sys == null) return "Model";
        return ProviderCatalog.displayName(sys);
    }

    private static String statusWord(int s) {
        return s < 300 ? "OK" : s < 400 ? "REDIRECT" : s == 400 ? "BAD REQUEST" : s == 401 ? "UNAUTHORIZED" : s == 404 ? "NOT FOUND" : s == 429 ? "TOO MANY REQUESTS"
                : s < 500 ? "CLIENT ERROR" : s == 502 ? "UPSTREAM FAILED" : "SERVER ERROR";
    }

    private static String human(long ms) { return ms < 1000 ? ms + " ms" : String.format(java.util.Locale.ROOT, "%.1f s", ms / 1000.0); }

    /** What the caller sent: the query string (decoded) or the request body. */
    private static String asked(Call c, int cap) {
        if (c.query() != null && !c.query().isEmpty()) {
            String q = redactQuery(c.query());
            try { q = java.net.URLDecoder.decode(q, StandardCharsets.UTF_8); } catch (IllegalArgumentException ignored) { /* show it as it came */ }
            return clean(q, cap);
        }
        return plainBody(c.requestType(), c.requestBody(), c.requestBytes(), cap);
    }

    private static String answered(Call c, int cap) {
        String type = c.responseType() == null ? "" : c.responseType().toLowerCase();
        if (type.contains("event-stream") && c.responseBody() != null) {
            String text = sseText(new String(c.responseBody(), StandardCharsets.UTF_8));
            return text.isEmpty() ? "" : clean(text, cap) + (c.responseBytes() > c.responseBody().length ? "  ...(cut)" : "");
        }
        return plainBody(c.responseType(), c.responseBody(), c.responseBytes(), cap);
    }

    private static String plainBody(String type, byte[] bytes, long total, int cap) {
        if (total <= 0 && (bytes == null || bytes.length == 0)) return "";
        if (!isText(type)) return "(" + total + " bytes, not text)";
        if (bytes == null || bytes.length == 0) return "(body not read by the application)";
        String shown = clean(new String(bytes, StandardCharsets.UTF_8), cap);
        return shown + (total > bytes.length ? "  ...(cut)" : "");
    }

    /** Joins the pieces of a Server-Sent-Events body back into the sentence the learner saw (spec: drop one space after "data:"). */
    static String sseText(String body) {
        StringBuilder out = new StringBuilder();
        for (String event : body.replace("\r\n", "\n").split("\n\n")) {
            StringBuilder data = new StringBuilder();
            boolean any = false;
            // A named event ("event:usage", "event:done", ...) is a control message, not part of the sentence.
            if (event.lines().anyMatch(l -> l.startsWith("event:") && !l.substring(6).trim().equals("message"))) continue;
            for (String l : event.split("\n", -1)) {
                if (!l.startsWith("data:")) continue;
                String v = l.substring(5);
                if (v.startsWith(" ")) v = v.substring(1);
                if (any) data.append('\n');
                data.append(v);
                any = true;
            }
            out.append(data);
        }
        return out.toString();
    }

    // ---- detailed style: every attribute of every step ----------------------------------------

    static String formatDetailed(Call c, TraceStore.TraceDto trace, Settings s) {
        StringBuilder b = new StringBuilder(512);
        b.append("API CALL trace=").append(line(c.traceId(), 64)).append("  ")
                .append(line(c.method(), 10)).append(' ').append(line(c.path(), 300))
                .append("  ->  ").append(c.status()).append(" in ").append(c.durationMs()).append(" ms")
                .append(c.streamed() ? " (streamed)" : "").append('\n');
        field(b, "when", TIME.format(c.at()));
        if (selectedEngine(c.engine()) != null) field(b, "engine", selectedEngine(c.engine()));
        field(b, "client", line(c.client(), 80));
        if (c.query() != null && !c.query().isEmpty()) field(b, "query", clean(redactQuery(c.query()), s.maxBodyChars()));
        field(b, "request", body(c.requestType(), c.requestBody(), c.requestBytes(), s.maxBodyChars()));
        field(b, "response", body(c.responseType(), c.responseBody(), c.responseBytes(), s.maxBodyChars()));
        if (c.error() != null) field(b, "error", clean(c.error(), 400));
        calls(b, trace);
        steps(b, trace, s);
        return b.toString().stripTrailing();
    }

    private static void calls(StringBuilder b, TraceStore.TraceDto t) {
        if (t == null || t.calls().isEmpty()) return;
        field(b, "code", t.calls().size() + "  (start offset, duration, full class . method)");
        for (TraceStore.FrameDto f : t.calls()) {
            b.append("      +").append(f.startMs()).append("ms ").append(f.durationMs() < 0 ? "running" : f.durationMs() + "ms")
                    .append("  ").append("  ".repeat(Math.max(f.depth(), 0))).append(line(f.type(), 160)).append('.').append(line(f.method(), 80));
            if (f.returnedStream()) b.append("  (returned a stream)");
            if (f.error() != null) b.append("  ERROR=").append(clean(f.error(), 240));
            b.append('\n');
        }
    }

    private static void steps(StringBuilder b, TraceStore.TraceDto t, Settings s) {
        if (t == null || t.spans().isEmpty()) {
            field(b, "steps", "none (no model, tool or vector-store step ran inside this call)");
            return;
        }
        field(b, "steps", t.spans().size() + "  (start offset, duration, step, attributes)");
        for (TraceStore.SpanDto sp : t.spans()) {
            b.append("      +").append(sp.startMs()).append("ms ")
                    .append(sp.durationMs() < 0 ? "running" : sp.durationMs() + "ms")
                    .append("  ").append("  ".repeat(Math.max(sp.depth(), 0))).append(line(sp.name(), 120));
            for (Map.Entry<String, String> a : sp.attrs().entrySet()) {
                b.append("  ").append(line(a.getKey(), 80)).append('=').append(clean(a.getValue(), 160));
            }
            if (sp.error() != null) b.append("  ERROR=").append(clean(sp.error(), 240));
            b.append('\n');
        }
        for (TraceStore.PromptDto p : t.prompts()) {
            b.append("      prompt round ").append(p.round()).append(": ").append(p.totalTokens()).append(" tokens (estimated):");
            for (TraceStore.SegmentDto sg : p.segments()) {
                b.append("  [").append(line(sg.kind(), 30)).append(' ').append(line(sg.label(), 60)).append(' ').append(sg.tokens()).append(']');
                if (s.includePromptText()) b.append(' ').append(clean(sg.text(), s.maxBodyChars()));
            }
            b.append('\n');
        }
    }

    private static void field(StringBuilder b, String name, String value) {
        b.append("  ").append(String.format("%-8s", name)).append(": ").append(value).append('\n');
    }

    private static String body(String type, byte[] bytes, long total, int max) {
        String ct = type == null || type.isBlank() ? "no content type" : line(type, 80);
        if (total <= 0 && (bytes == null || bytes.length == 0)) return "(empty)";
        if (!isText(type)) return "[" + ct + ", " + total + " bytes] (not text, not logged)";
        if (max == 0) return "[" + ct + ", " + total + " bytes] (body logging is off: lab.journal.max-body-chars=0)";
        if (bytes == null || bytes.length == 0) return "[" + ct + ", " + total + " bytes] (the application never read this body, so none was captured)";
        String text = new String(bytes == null ? new byte[0] : bytes, StandardCharsets.UTF_8);
        String shown = clean(redact(text), max);
        long cut = total - (bytes == null ? 0 : bytes.length);
        return "[" + ct + ", " + total + " bytes] " + shown + (cut > 0 ? "  ...(" + cut + " more bytes not logged)" : "");
    }

    private static boolean isText(String type) {
        if (type == null) return true; // unknown: treat as text; the content is still escaped and redacted
        String t = type.toLowerCase();
        return t.startsWith("text/") || t.contains("json") || t.contains("xml") || t.contains("x-www-form-urlencoded") || t.contains("event-stream");
    }

    // ---- safety -------------------------------------------------------------------------------

    private static final Pattern JSON_SECRET = Pattern.compile(
            "(?i)(\"(?:api[-_]?key|password|passwd|secret|authorization|access[-_]?token|refresh[-_]?token|token|x-lab-key)\"\\s*:\\s*)\"(?:\\\\.|[^\"\\\\])*\"");
    private static final Pattern KEY_TOKEN = ProviderCatalog.keyPattern(16, "A-Za-z0-9_\\-");   // every known provider key shape, one list
    private static final Pattern BEARER = Pattern.compile("(?i)\\bbearer\\s+[A-Za-z0-9._~+/=-]{8,}");
    private static final Pattern QUERY_SECRET = Pattern.compile(
            "(?i)((?:^|&)(?:api[-_]?key|key|password|secret|token|access[-_]?token)=)[^&]*");

    /** Replaces anything that looks like a secret. Applied to every logged text. */
    static String redact(String s) {
        if (s == null) return "";
        String r = JSON_SECRET.matcher(s).replaceAll("$1\"[REDACTED]\"");
        r = KEY_TOKEN.matcher(r).replaceAll("[REDACTED]");
        return BEARER.matcher(r).replaceAll("Bearer [REDACTED]");
    }

    static String redactQuery(String q) { return redact(QUERY_SECRET.matcher(q).replaceAll("$1[REDACTED]")); }

    private static String clean(String s, int max) { return line(redact(s), max); }

    /**
     * One line, no control characters. This is what stops log forging: user text containing a line break
     * (or a fake "API CALL ..." header) is shown as the two characters backslash-n, never as a real new line.
     */
    static String line(String s, int max) {
        if (s == null) return "";
        StringBuilder o = new StringBuilder(Math.min(s.length(), max) + 16);
        int i = 0;
        for (; i < s.length() && o.length() < max; i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '\n' -> o.append("\\n");
                case '\r' -> o.append("\\r");
                case '\t' -> o.append("\\t");
                default -> {
                    if (ch < 0x20 || ch == 0x7f || ch == 0x2028 || ch == 0x2029) o.append(String.format("\\u%04x", (int) ch));
                    else o.append(ch);
                }
            }
        }
        if (i < s.length()) o.append("...(").append(s.length() - i).append(" more characters)");
        return o.toString();
    }
}
