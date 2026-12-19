package com.aiengineering.trace;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The journal entry is a pure function of the call: these tests pin what is shown, and what must never be shown. */
class ApiJournalTest {

    private static final ApiJournal.Settings S = new ApiJournal.Settings(true, 4000, false, true);   // detailed style
    private static final ApiJournal.Settings SIMPLE = ApiJournal.Settings.defaults();

    private static ApiJournal.Call call(String reqType, String req, String resType, String res) {
        byte[] rq = req == null ? new byte[0] : req.getBytes(StandardCharsets.UTF_8), rs = res == null ? new byte[0] : res.getBytes(StandardCharsets.UTF_8);
        return new ApiJournal.Call("ab12cd34", Instant.parse("2026-12-18T10:00:00Z"), "POST", "/lab/count", "x=1", "127.0.0.1",
                200, 42, false, null, reqType, rq, rq.length, resType, rs, rs.length);
    }

    /** Same order as TraceSpanHandler (a LinkedHashMap); Map.of() would shuffle between JVM runs. */
    private static Map<String, String> ordered(String... kv) {
        var m = new java.util.LinkedHashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private static TraceStore.TraceDto trace(List<TraceStore.SpanDto> spans, List<TraceStore.PromptDto> prompts) {
        return new TraceStore.TraceDto("ab12cd34", "POST", "/lab/count", 200, 42, true, spans, prompts);
    }

    @Test
    void entryShowsWhoWhatStatusDurationAndBothBodies() {
        String e = ApiJournal.format(call("application/json", "{\"text\":\"hi\"}", "application/json", "{\"inputTokens\":9}"), trace(List.of(), List.of()), S);
        assertThat(e).startsWith("API CALL trace=ab12cd34  POST /lab/count  ->  200 in 42 ms");
        assertThat(e).contains("client  : 127.0.0.1", "query   : x=1", "{\"text\":\"hi\"}", "{\"inputTokens\":9}", "[application/json, 13 bytes]");
        assertThat(e).contains("steps   : none");
    }

    @Test
    void stepsAreIndentedByDepthWithTimingsAndAttributes() {
        var spans = List.of(
                new TraceStore.SpanDto(1, 0, "chat.client", 0, 0, 900, null, Map.of()),
                new TraceStore.SpanDto(2, 1, "gen_ai.client.operation", 1, 5, 880, null, ordered("gen_ai.usage.input_tokens", "19", "gen_ai.usage.output_tokens", "7")),
                new TraceStore.SpanDto(3, 1, "tool.call", 1, 890, -1, "IllegalStateException: boom", Map.of()));
        String e = ApiJournal.format(call(null, null, null, null), trace(spans, List.of()), S);
        assertThat(e).contains("steps   : 3");
        assertThat(e).contains("+0ms 900ms  chat.client");
        assertThat(e).contains("+5ms 880ms    gen_ai.client.operation  gen_ai.usage.input_tokens=19  gen_ai.usage.output_tokens=7");
        assertThat(e).contains("+890ms running    tool.call  ERROR=IllegalStateException: boom");
    }

    @Test
    void promptTextIsHiddenUnlessAskedFor() {
        var prompts = List.of(new TraceStore.PromptDto(1, List.of(new TraceStore.SegmentDto("user", "question", 9, 3, "my secret plan")), 3));
        String hidden = ApiJournal.format(call(null, null, null, null), trace(List.of(new TraceStore.SpanDto(1, 0, "x", 0, 0, 1, null, Map.of())), prompts), S);
        assertThat(hidden).contains("prompt round 1: 3 tokens", "[user question 3]").doesNotContain("my secret plan");
        String shown = ApiJournal.format(call(null, null, null, null), trace(List.of(new TraceStore.SpanDto(1, 0, "x", 0, 0, 1, null, Map.of())), prompts),
                new ApiJournal.Settings(true, 4000, true, true));
        assertThat(shown).contains("my secret plan");
    }

    @Test
    void secretsAreRedactedInBodiesQueryAndResponses() {
        String body = "{\"apiKey\":\"AAA-111\",\"password\":\"p\\\"w\",\"token\":\"T0K\",\"tokens\":12,\"text\":\"ok\"}";
        var c = new ApiJournal.Call("t", Instant.now(), "POST", "/x", "q=1&api_key=SECRET1&token=SECRET2", "c", 401, 1, false, null,
                "application/json", body.getBytes(StandardCharsets.UTF_8), body.length(),
                "application/json", "{\"detail\":\"bad key sk-ant-api03-ABCDEFGHIJKLMNOP and Bearer abcdefgh12345678\"}".getBytes(StandardCharsets.UTF_8), 70);
        String e = ApiJournal.format(c, null, S);
        assertThat(e).doesNotContain("AAA-111", "T0K", "SECRET1", "SECRET2", "sk-ant-api03", "abcdefgh12345678", "p\\\"w");
        assertThat(e).contains("[REDACTED]").contains("\"tokens\":12").contains("\"text\":\"ok\"").contains("q=1");
    }

    @Test
    void userTextWithLineBreaksCannotForgeAnotherEntry() {
        String evil = "hi\n2026-12-18 10:00:00.000 | API CALL trace=evil  GET /admin  ->  200 in 1 ms\r\n  client : 6.6.6.6";
        String e = ApiJournal.format(call("text/plain", evil, "text/plain", "ok"), null, S);
        assertThat(e.lines().filter(l -> l.startsWith("API CALL")).count()).isEqualTo(1);
        assertThat(e.lines().allMatch(l -> l.startsWith("API CALL") || l.startsWith("  "))).isTrue();
        assertThat(e).contains("hi\\n2026-12-18").contains("\\r\\n");
    }

    @Test
    void longBodiesAreCutAndSaySo() {
        String big = "a".repeat(10_000);
        var c = new ApiJournal.Call("t", Instant.now(), "POST", "/x", null, "c", 200, 1, false, null,
                "text/plain", big.substring(0, 100).getBytes(StandardCharsets.UTF_8), 10_000, "text/plain", new byte[0], 0);
        String e = ApiJournal.format(c, null, new ApiJournal.Settings(true, 50, false, true));
        assertThat(e).contains("[text/plain, 10000 bytes]").contains("9900 more bytes not logged");
        assertThat(e).contains("...(50 more characters)");
    }

    @Test
    void binaryBodiesAreNotPrinted() {
        var c = new ApiJournal.Call("t", Instant.now(), "GET", "/img", null, "c", 200, 1, false, null,
                null, new byte[0], 0, "image/png", new byte[]{1, 2, 3}, 3);
        assertThat(ApiJournal.format(c, null, S)).contains("[image/png, 3 bytes] (not text, not logged)");
    }

    @Test
    void streamedAndFailedCallsAreMarked() {
        var c = new ApiJournal.Call("t", Instant.now(), "GET", "/chat/stream", "q=a", "c", 500, 1500, true, "IllegalStateException: nope",
                null, new byte[0], 0, "text/event-stream", "data: hi\n\n".getBytes(StandardCharsets.UTF_8), 10);
        String e = ApiJournal.format(c, null, S);
        assertThat(e).contains("->  500 in 1500 ms (streamed)").contains("error   : IllegalStateException: nope").contains("data: hi\\n\\n");
    }

    // ---- simple style (the default) -------------------------------------------------------------

    private static Map<String, String> ordered2(String... kv) { return ordered(kv); }

    @Test
    void theModelStepNamesTheEngineThatServedIt() {
        for (var e : Map.of("springai", "Spring AI", "plain", "plain Java", "sdk", "Anthropic SDK").entrySet()) {
            var spans = List.of(new TraceStore.SpanDto(1, 0, "gen_ai.client.operation", 0, 0, 1000, null,
                    ordered2("gen_ai.system", "anthropic", "gen_ai.request.model", "m", "app.llm.engine", e.getKey(), "gen_ai.usage.input_tokens", "3", "gen_ai.usage.output_tokens", "4")));
            var c = new ApiJournal.Call("a1b2c3d4", Instant.now(), "GET", "/chat", "q=x", "c", 200, 1000, false, null,
                    null, new byte[0], 0, "text/plain", "ok".getBytes(StandardCharsets.UTF_8), 2);
            assertThat(ApiJournal.format(c, trace(spans, List.of()), SIMPLE))
                    .as(e.getKey()).contains("1. Claude m   via " + e.getValue() + "   1.0 s   3 in / 4 out tokens");
        }
        var oa = List.of(new TraceStore.SpanDto(1, 0, "gen_ai.client.operation", 0, 0, 1000, null, ordered2("gen_ai.system", "openai", "gen_ai.request.model", "m", "app.llm.engine", "sdk")));
        var oc = new ApiJournal.Call("a1b2c3d4", Instant.now(), "GET", "/chat", "q=x", "c", 200, 1000, false, null, null, new byte[0], 0, "text/plain", "ok".getBytes(StandardCharsets.UTF_8), 2);
        assertThat(ApiJournal.format(oc, trace(oa, List.of()), SIMPLE)).as("the SDK label follows the provider").contains("OpenAI m   via OpenAI SDK");
        for (var g : Map.of("opencode", "OpenCode", "aicredits", "AICredits").entrySet()) {
            var gs = List.of(new TraceStore.SpanDto(1, 0, "gen_ai.client.operation", 0, 0, 1000, null, ordered2("gen_ai.system", g.getKey(), "gen_ai.request.model", "m", "app.llm.engine", "sdk", "gen_ai.response.finish_reasons", "[\"STOP\"]")));
            var gc = new ApiJournal.Call("a1b2c3d4", Instant.now(), "GET", "/chat", "q=x", "c", 200, 1000, false, null, null, new byte[0], 0, "text/plain", "ok".getBytes(StandardCharsets.UTF_8), 2);
            assertThat(ApiJournal.format(gc, trace(gs, List.of()), SIMPLE)).as(g.getKey()).contains(g.getValue() + " m   via OpenAI SDK").contains("stop").doesNotContain("STOP");
        }
        var none = List.of(new TraceStore.SpanDto(1, 0, "gen_ai.client.operation", 0, 0, 1000, null, ordered2("gen_ai.system", "anthropic", "gen_ai.request.model", "m")));
        var c = new ApiJournal.Call("a1b2c3d4", Instant.now(), "GET", "/chat", "q=x", "c", 200, 1000, false, null, null, new byte[0], 0, "text/plain", "ok".getBytes(StandardCharsets.UTF_8), 2);
        assertThat(ApiJournal.format(c, trace(none, List.of()), SIMPLE)).as("no switch in the app: no engine text").doesNotContain(" via ");
    }

    @Test
    void simpleEntryTellsTheStoryInPlainWords() {
        var spans = List.of(
                new TraceStore.SpanDto(1, 0, "spring.ai.chat.client", 0, 0, 900, null, Map.of()),
                new TraceStore.SpanDto(2, 1, "spring.ai.advisor", 1, 2, 880, null, Map.of("spring.ai.advisor.name", "PromptCaptureAdvisor")),
                new TraceStore.SpanDto(3, 1, "gen_ai.client.operation", 1, 5, 1780, null, ordered2("gen_ai.system", "anthropic", "gen_ai.request.model", "claude-sonnet-5-5",
                        "gen_ai.usage.input_tokens", "17", "gen_ai.usage.output_tokens", "5", "gen_ai.response.finish_reasons", "[\"end_turn\"]")),
                new TraceStore.SpanDto(4, 3, "okhttp.requests", 2, 20, 1142, null, ordered2("host", "api.anthropic.com", "status", "200")));
        var c = new ApiJournal.Call("5e856ecc", Instant.now(), "GET", "/chat", "q=Say%20hi%20in%203%20words", "c", 200, 1919, false, null,
                null, new byte[0], 0, "text/plain", "Hello, Java developer!".getBytes(StandardCharsets.UTF_8), 22);
        String e = ApiJournal.format(c, trace(spans, List.of()), SIMPLE);
        assertThat(e).isEqualTo(String.join("\n",
                ">> GET /chat   200 OK   1.9 s   trace 5e856ecc",
                "   time     : total 1.9 s   |   api wait 1.1 s (60%)   |   library work 638 ms (33%)   |   your code 139 ms (7%)   |   1 model call, 1 http call, 0 methods",
                "   asked    : q=Say hi in 3 words",
                "   steps    : 1. Claude claude-sonnet-5-5   1.8 s   17 in / 5 out tokens   end_turn",
                "                 via api.anthropic.com   HTTP 200   1.1 s",
                "                 phases   prepare 15 ms  |  api wait 1.1 s  |  finish 623 ms",
                "   answered : Hello, Java developer!"));
    }

    @Test
    void simpleEntryHidesSpringPlumbingAndNumbersOnlyRealSteps() {
        var spans = List.of(
                new TraceStore.SpanDto(1, 0, "spring.ai.advisor", 0, 0, 5, null, Map.of("spring.ai.advisor.name", "Tool Calling Advisor")),
                new TraceStore.SpanDto(2, 0, "gen_ai.client.operation", 0, 1, 200, null, ordered2("gen_ai.operation.name", "embedding", "gen_ai.request.model", "text-embedding-3-small", "gen_ai.usage.input_tokens", "8")),
                new TraceStore.SpanDto(3, 0, "db.vector.client.operation", 0, 210, 30, null, Map.of("db.system", "pgvector")),
                new TraceStore.SpanDto(4, 0, "spring.ai.tool", 0, 250, 12, "IllegalStateException: boom", Map.of("spring.ai.tool.definition.name", "getWeather")));
        String e = ApiJournal.format(call("application/json", "{}", "application/json", "{}"), trace(spans, List.of()), SIMPLE);
        assertThat(e).contains("1. Embedding model text-embedding-3-small   200 ms   8 in tokens", "2. Vector search (pgvector)   30 ms", "3. Tool getWeather   12 ms   FAILED: IllegalStateException: boom")
                .doesNotContain("Tool Calling Advisor", "spring.ai");
    }

    @Test
    void simpleEntryWithoutStepsSaysItWasPlainJava() {
        String e = ApiJournal.format(call("application/json", "{\"text\":\"hi\"}", "application/json", "{\"inputTokens\":9}"), trace(List.of(), List.of()), SIMPLE);
        assertThat(e).startsWith(">> POST /lab/count   200 OK   42 ms   trace ab12cd34")
                .contains("time     : total 42 ms   |   0 model calls, 0 http calls, 0 methods", "asked    : x=1", "steps    : none (plain Java code", "answered : {\"inputTokens\":9}");
        assertThat(e.lines().count()).as("short: header, time, asked, steps, answered").isEqualTo(5);
    }

    @Test
    void simpleEntryRebuildsAStreamedSentence() {
        String sse = "data: Hello\n\ndata:  world\n\ndata: line1\ndata: line2\n\n";
        var c = new ApiJournal.Call("t", Instant.now(), "GET", "/chat/stream", "q=a", "c", 200, 2048, true, null,
                null, new byte[0], 0, "text/event-stream", sse.getBytes(StandardCharsets.UTF_8), sse.length());
        String e = ApiJournal.format(c, null, SIMPLE);
        assertThat(e).contains("(streamed)", "answered : Hello world" + "line1\\nline2".replace("\\n", "\\n"));
        assertThat(ApiJournal.sseText(sse)).isEqualTo("Hello worldline1\nline2");
    }

    @Test
    void simpleEntryShowsFailuresAsFailedWithTheReason() {
        var c = new ApiJournal.Call("t", Instant.now(), "POST", "/lab/count", null, "c", 429, 3, false, null,
                "application/json", "{}".getBytes(StandardCharsets.UTF_8), 2, "application/json", "{\"error\":\"Too many requests\"}".getBytes(StandardCharsets.UTF_8), 30);
        String e = ApiJournal.format(c, null, SIMPLE);
        assertThat(e).contains("429 TOO MANY REQUESTS   3 ms", "failed   : {\"error\":\"Too many requests\"}").doesNotContain("answered");
    }

    @Test
    void simpleEntryIsStillSafe() {
        String evil = "{\"text\":\"hi\\n\",\"apiKey\":\"SECRET\"}\n>> GET /admin   200 OK   1 ms   trace evil";
        var c = new ApiJournal.Call("t", Instant.now(), "POST", "/x", "token=SECRET2&q=a%0Ab", "c", 200, 1, false, null,
                "application/json", evil.getBytes(StandardCharsets.UTF_8), evil.length(), "text/plain", "sk-ant-api03-ABCDEFGHIJKLMNOP".getBytes(StandardCharsets.UTF_8), 30);
        String e = ApiJournal.format(c, null, SIMPLE);
        assertThat(e).doesNotContain("SECRET", "sk-ant-api03");
        assertThat(e.lines().filter(l -> l.startsWith(">>")).count()).isEqualTo(1);
        assertThat(e.lines().allMatch(l -> l.startsWith(">>") || l.startsWith("   "))).isTrue();
    }

    @Test
    void simpleEntryCutsLongTextShort() {
        String big = "a".repeat(2000);
        var c = new ApiJournal.Call("t", Instant.now(), "POST", "/x", null, "c", 200, 1, false, null,
                "text/plain", big.getBytes(StandardCharsets.UTF_8), 2000, "text/plain", new byte[0], 0);
        assertThat(ApiJournal.format(c, null, SIMPLE).lines().filter(l -> l.contains("asked")).findFirst().orElseThrow().length()).isLessThan(340);
    }

    @Test
    void aStandaloneHttpCallIsANumberedStepNotASubLine() {
        var spans = List.of(new TraceStore.SpanDto(1, 0, "http.client.requests", 0, 0, 357, null,
                ordered("client.name", "api.anthropic.com", "method", "POST", "uri", "/v1/messages/count_tokens", "status", "200")));
        String e = ApiJournal.format(call("application/json", "{}", "application/json", "{}"), trace(spans, List.of()), SIMPLE);
        assertThat(e).contains("steps    : 1. HTTP call POST api.anthropic.com/v1/messages/count_tokens   HTTP 200   357 ms").doesNotContain("via ?");
    }

    @Test
    void streamControlEventsAreNotPartOfTheAnswer() {
        String sse = "data: Hi\n\ndata:  there\n\nevent:usage\ndata: {\"in\":25,\"out\":17}\n\n";
        assertThat(ApiJournal.sseText(sse)).isEqualTo("Hi there");
    }

    @Test
    void aFailureWithNoBodyStillSaysSo() {
        var c = new ApiJournal.Call("t", Instant.now(), "GET", "/nope", null, "c", 404, 8, false, null, null, new byte[0], 0, null, new byte[0], 0);
        assertThat(ApiJournal.format(c, null, SIMPLE)).contains("404 NOT FOUND", "failed   : (no response body)");
    }

    @Test
    void anHttpCallInsideAModelStepIsItsSubLineEvenWhenNotLinkedAsAChildSpan() {
        var spans = List.of(
                new TraceStore.SpanDto(1, 0, "gen_ai.client.operation", 0, 0, 1200, null, ordered("gen_ai.system", "anthropic", "gen_ai.request.model", "m")),
                new TraceStore.SpanDto(2, 0, "http.client.requests", 0, 10, 1180, null, ordered("client.name", "api.anthropic.com", "status", "200")),
                new TraceStore.SpanDto(3, 0, "http.client.requests", 0, 1300, 50, null, ordered("client.name", "api.anthropic.com", "method", "GET", "uri", "/v1/models/{id}", "status", "200")));
        String e = ApiJournal.format(call("application/json", "{}", "application/json", "{}"), trace(spans, List.of()), SIMPLE);
        assertThat(e).contains("1. Claude m   1.2 s", "via api.anthropic.com   HTTP 200   1.2 s", "2. HTTP call GET api.anthropic.com/v1/models/{id}");
        assertThat(e.lines().filter(l -> l.contains(". HTTP call") || l.contains(". Claude")).count()).isEqualTo(2);
    }

    // ---- code flow (class and method traceability) ---------------------------------------------

    private static TraceStore.TraceDto withCalls(List<TraceStore.FrameDto> calls, List<TraceStore.SpanDto> spans) {
        return new TraceStore.TraceDto("ab12cd34", "GET", "/chat", 200, 100, true, spans, List.of(), calls);
    }

    /** One table row as the journal prints it: start, took and layer are left-aligned in fixed columns, then the call. */
    private static String row(int layerWidth, String start, String took, String layer, String call) {
        return String.format("%-10s%-9s%-" + layerWidth + "s%s", start, took, layer, call);
    }

    /** The layer column is as wide as the longest tag plus two spaces. */
    private static int w(String longestTag) { return longestTag.length() + 2;
    }

    @Test
    void simpleEntryShowsYourMethodsAndTheStepsTheyCausedAsOneIndentedFlow() {
        var calls = List.of(
                new TraceStore.FrameDto("com.aiengineering.llm_fundamentals.api.ChatController", "chat(String)", 0, 0, 1900, null, false),
                new TraceStore.FrameDto("com.aiengineering.llm_fundamentals.application.ChatService", "ask(String)", 1, 2, 1890, null, false),
                new TraceStore.FrameDto("com.aiengineering.llm_fundamentals.infrastructure.springai.SpringAiLlmChat", "call(String)", 2, 4, 1880, null, false));
        var spans = List.of(
                new TraceStore.SpanDto(1, 0, "spring.ai.chat.client", 0, 10, 1800, null, Map.of()),
                new TraceStore.SpanDto(2, 1, "gen_ai.client.operation", 1, 20, 1700, null, ordered("gen_ai.system", "anthropic", "gen_ai.request.model", "m", "gen_ai.usage.input_tokens", "3", "gen_ai.usage.output_tokens", "4")),
                new TraceStore.SpanDto(3, 2, "okhttp.requests", 2, 30, 1500, null, ordered("host", "api.anthropic.com", "status", "200")));
        String e = ApiJournal.format(call(null, null, "text/plain", "hi"), withCalls(calls, spans), SIMPLE);
        String pad = " ".repeat(14);   // continuation lines start under the text after "   flow     : "; each nesting level adds two more spaces
        int w = w("[llm-fundamentals/infrastructure.springai]");
        assertThat(e).contains(String.join("\n",
                "   flow     : " + row(w, "start", "took", "layer", "call"),
                pad + row(w, "+0 ms", "1.9 s", "[llm-fundamentals/api]", "ChatController.chat(String)"),
                pad + row(w, "+2 ms", "1.9 s", "[llm-fundamentals/application]", "  ChatService.ask(String)"),
                pad + row(w, "+4 ms", "1.9 s", "[llm-fundamentals/infrastructure.springai]", "    SpringAiLlmChat.call(String)"),
                pad + row(w, "+20 ms", "1.7 s", "[model/anthropic]", "      Claude m   3 in / 4 out tokens"),
                pad + row(w, "+30 ms", "1.5 s", "[http]", "        via api.anthropic.com   HTTP 200")));
        assertThat(e).doesNotContain("steps    :");
    }

    @Test
    void classesFromTheSharedLibrariesAreTaggedWithTheLibraryTheyComeFrom() {
        var calls = List.of(
                new TraceStore.FrameDto("com.aiengineering.structured_output.infrastructure.plain.SchemaPromptStructuredLlm", "one(String,String,Class)", 0, 0, 30, null, false),
                new TraceStore.FrameDto("com.aiengineering.llm.plain.PlainLlmChat", "complete(ChatRequest)", 1, 2, 28, null, false),
                new TraceStore.FrameDto("com.aiengineering.plainllm.AnthropicMessages", "send(MessagesRequest)", 2, 4, 26, null, false),
                new TraceStore.FrameDto("com.aiengineering.sdkllm.AnthropicSdk", "send(MessagesRequest)", 2, 5, 25, null, false));
        String e = ApiJournal.format(call(null, null, "text/plain", "hi"), withCalls(calls, List.of()), SIMPLE);
        int w = w("[structured-output/infrastructure.plain]");
        assertThat(e).contains(row(w, "+0 ms", "30 ms", "[structured-output/infrastructure.plain]", "SchemaPromptStructuredLlm.one(String,String,Class)"))
                .contains(row(w, "+2 ms", "28 ms", "[llm-engines/plain]", "  PlainLlmChat.complete(ChatRequest)"))
                .contains(row(w, "+4 ms", "26 ms", "[plain-llm]", "    AnthropicMessages.send(MessagesRequest)"))
                .contains(row(w, "+5 ms", "25 ms", "[sdk-llm]", "    AnthropicSdk.send(MessagesRequest)"));
    }

    @Test
    void flowMarksFailuresAndStreamsAndPutsLateStepsAtTopLevel() {
        var calls = List.of(new TraceStore.FrameDto("com.x.Ctl", "stream(String)", 0, 0, 3, "IllegalStateException: nope", true));
        var spans = List.of(new TraceStore.SpanDto(1, 0, "gen_ai.client.operation", 0, 500, 900, null, ordered("gen_ai.system", "openai", "gen_ai.request.model", "gpt")));
        String e = ApiJournal.format(call(null, null, "text/plain", "hi"), withCalls(calls, spans), SIMPLE);
        int w = w("[model/openai]");
        assertThat(e).contains(row(w, "+0 ms", "3 ms", "[com.x]", "Ctl.stream(String)   (returned a stream: the real work continues after the method returns)   FAILED: IllegalStateException: nope"))
                .contains("\n" + " ".repeat(14) + row(w, "+500 ms", "900 ms", "[model/openai]", "OpenAI gpt"));   // started after the method returned: not nested under it
    }

    @Test
    void aClassFromAnotherCodeBaseShowsItsOwnPackageInsteadOfABlank() {
        var calls = List.of(new TraceStore.FrameDto("com.acme.billing.Invoicer", "send()", 0, 0, 5, null, false),
                new TraceStore.FrameDto("Loose", "run()", 1, 1, 2, null, false));
        String e = ApiJournal.format(call(null, null, null, null), withCalls(calls, List.of()), SIMPLE);
        assertThat(e).contains("[com.acme.billing]", "Invoicer.send()", "[default package]", "Loose.run()");
    }

    @Test
    void aClassInAModulesRootPackageIsTaggedWithJustTheModule() {
        var calls = List.of(new TraceStore.FrameDto("com.aiengineering.rag.RagService", "answer(String)", 0, 0, 5, null, false));
        assertThat(ApiJournal.format(call(null, null, null, null), withCalls(calls, List.of()), SIMPLE)).contains(row(w("[rag]"), "+0 ms", "5 ms", "[rag]", "RagService.answer(String)"));
    }

    @Test
    void detailedEntryListsFullClassNamesWithTheirDepth() {
        var calls = List.of(new TraceStore.FrameDto("com.aiengineering.llm_fundamentals.api.ChatController", "chat(String)", 0, 0, 12, null, false),
                new TraceStore.FrameDto("com.aiengineering.llm_fundamentals.application.ChatService", "ask(String)", 1, 1, 10, null, false));
        String e = ApiJournal.format(call(null, null, null, null), withCalls(calls, List.of()), S);
        assertThat(e).contains("code    : 2", "+0ms 12ms  com.aiengineering.llm_fundamentals.api.ChatController.chat(String)",
                "+1ms 10ms    com.aiengineering.llm_fundamentals.application.ChatService.ask(String)");
    }

    @Test
    void methodNamesFromTheTraceAreEscapedToo() {
        var calls = List.of(new TraceStore.FrameDto("com.x.Evil\n>> GET /admin", "m(String)", 0, 0, 1, null, false));
        String e = ApiJournal.format(call(null, null, null, null), withCalls(calls, List.of()), SIMPLE);
        assertThat(e.lines().filter(l -> l.startsWith(">>")).count()).isEqualTo(1);
    }

    @Test
    void everyCallIsListedIncludingInstantParameterlessOnes() {
        var calls = List.of(
                new TraceStore.FrameDto("com.x.api.Ctl", "compare(String)", 0, 0, 30, null, false),
                new TraceStore.FrameDto("com.x.application.Reg", "all()", 1, 1, 0, null, false),
                new TraceStore.FrameDto("com.x.infrastructure.P", "displayName()", 1, 2, 0, null, false),
                new TraceStore.FrameDto("com.x.infrastructure.P", "info()", 1, 3, 25, null, false),
                new TraceStore.FrameDto("com.x.infrastructure.P", "check()", 1, 29, 0, "IllegalStateException: no", false),
                new TraceStore.FrameDto("com.x.infrastructure.P", "rate(String)", 1, 29, 0, null, false));
        String e = ApiJournal.format(call(null, null, "text/plain", "hi"), withCalls(calls, List.of()), SIMPLE);
        assertThat(e).contains("Ctl.compare(String)", "Reg.all()", "P.displayName()", "P.info()", "P.check()",
                "FAILED: IllegalStateException: no", "P.rate(String)").doesNotContain("hidden");
    }

    @Test
    void timeLineMergesOverlappingStepsAndNeverExceedsTheTotal() {
        // two steps overlap (a model step 100..900 containing http 150..850, and a tool 800..1000): union is 100..1000 = 900 ms
        var spans = List.of(
                new TraceStore.SpanDto(1, 0, "gen_ai.client.operation", 0, 100, 800, null, ordered("gen_ai.system", "openai", "gen_ai.request.model", "m")),
                new TraceStore.SpanDto(2, 1, "okhttp.requests", 1, 150, 700, null, ordered("host", "api.openai.com", "status", "200")),
                new TraceStore.SpanDto(3, 0, "spring.ai.tool", 0, 800, 200, null, ordered("spring.ai.tool.definition.name", "t")));
        var c = new ApiJournal.Call("t", Instant.now(), "GET", "/x", null, "c", 200, 1000, false, null, null, new byte[0], 0, null, new byte[0], 0);
        assertThat(ApiJournal.timeLine(c, withCalls(List.of(), spans)))
                .isEqualTo("total 1.0 s   |   api wait 700 ms (70%)   |   library work 200 ms (20%)   |   your code 100 ms (10%)   |   1 model call, 1 http call, 0 methods");
    }

    // ---- phases: where the time of a model step went -----------------------------------------

    private static List<TraceStore.SpanDto> modelStepWithHttp(long stepStart, long stepDur, long httpStart, long httpDur) {
        return List.of(
                new TraceStore.SpanDto(1, 0, "gen_ai.client.operation", 1, stepStart, stepDur, null, ordered("gen_ai.system", "anthropic", "gen_ai.request.model", "m")),
                new TraceStore.SpanDto(2, 1, "okhttp.requests", 2, httpStart, httpDur, null, ordered("host", "api.anthropic.com", "status", "200")));
    }

    private static final List<TraceStore.FrameDto> CTRL = List.of(
            new TraceStore.FrameDto("com.aiengineering.x.api.C", "go(String)", 0, 0, 2000, null, false));

    @Test
    void theFirstCallToAHostShowsItsColdStartInTheTimeLineAndTheTimePartsStillAddUp() {
        // step 65..1864, HTTP 599..1666: prepare 534 ms + finish 198 ms are the cold start; api wait is 1067 ms
        var c = new ApiJournal.Call("t", Instant.now(), "GET", "/x", null, "c", 200, 2000, false, null, null, new byte[0], 0, null, new byte[0], 0);
        var t = withCalls(CTRL, modelStepWithHttp(65, 1799, 599, 1067));
        String cold = ApiJournal.format(c, t, SIMPLE, host -> true);
        assertThat(cold).contains("time     : total 2.0 s   |   api wait 1.1 s (53%)   |   library work 0 ms (0%)   |   your code 201 ms (10%)   |   cold start 732 ms (37%, first call to api.anthropic.com)")
                .contains("1 model call, 1 http call, 1 method").contains("(first call to api.anthropic.com since the app started: includes one-time Java warm-up)");
        String warm = ApiJournal.format(c, t, SIMPLE, host -> false);
        assertThat(warm).doesNotContain("cold start").contains("library work 732 ms (37%)");
    }

    @Test
    void phasesSplitAModelStepIntoPrepareApiWaitAndFinish() {
        // the real cold call measured on 2026-12-19: step 65..1864, HTTP 599..1666
        String e = ApiJournal.format(call(null, null, "text/plain", "hi"), withCalls(CTRL, modelStepWithHttp(65, 1799, 599, 1067)), SIMPLE);
        assertThat(e).contains("phases   prepare 534 ms  |  api wait 1.1 s  |  finish 198 ms");
        // the phases line sits under the model step and its "via" line, indented the same as "via"
        String[] lines = e.split("\n");
        int via = -1, ph = -1;
        for (int i = 0; i < lines.length; i++) { if (lines[i].contains("via api.anthropic.com")) via = i; if (lines[i].contains("phases")) ph = i; }
        assertThat(ph).isEqualTo(via + 1);
        assertThat(lines[ph].indexOf("phases")).isEqualTo(lines[via].indexOf("via"));
    }

    @Test
    void phasesAlsoWorkWhenNoMethodFramesExistAndNeverGoNegative() {
        // grouping allows the HTTP call to end up to 5 ms after its step (clock rounding): finish clamps to 0 instead of going negative
        String e = ApiJournal.format(call(null, null, "text/plain", "hi"), trace(modelStepWithHttp(10, 100, 10, 103), List.of()), SIMPLE);
        assertThat(e).contains("phases   prepare 0 ms  |  api wait 103 ms  |  finish 0 ms");
        // an HTTP call that starts BEFORE the step is not part of it: no phases line at all
        assertThat(ApiJournal.format(call(null, null, "text/plain", "hi"), trace(modelStepWithHttp(10, 100, 9, 101), List.of()), SIMPLE)).doesNotContain("phases");
    }

    @Test
    void aStreamedCallCallsTheLastPhaseStreamingBecauseTheHttpStepEndsWhenTheReplyStarts() {
        var c = new ApiJournal.Call("5e856ecc", Instant.now(), "GET", "/chat/stream", "q=x", "c", 200, 1700, true, null,
                null, new byte[0], 0, "text/event-stream", new byte[0], 0);
        String e = ApiJournal.format(c, withCalls(CTRL, modelStepWithHttp(0, 1700, 20, 952)), SIMPLE);
        assertThat(e).contains("phases   prepare 20 ms  |  api wait 952 ms  |  streaming 728 ms").doesNotContain("finish");
    }

    @Test
    void firstCallToAHostIsMarkedOnlyOnce() {
        java.util.Set<String> seen = new java.util.HashSet<>();
        var t = withCalls(CTRL, modelStepWithHttp(65, 1799, 599, 1067));
        String first = ApiJournal.format(call(null, null, "text/plain", "hi"), t, SIMPLE, seen::add);
        String second = ApiJournal.format(call(null, null, "text/plain", "hi"), t, SIMPLE, seen::add);
        assertThat(first).contains("(first call to api.anthropic.com since the app started: includes one-time Java warm-up)");
        assertThat(second).contains("phases   prepare").doesNotContain("first call");
        // the plain 3-argument form never claims a first call
        assertThat(ApiJournal.format(call(null, null, "text/plain", "hi"), t, SIMPLE)).doesNotContain("first call");
    }

    @Test
    void aToolStepGetsNoPhasesLineAndANonHttpModelStepNeitherDoes() {
        var spans = List.of(
                new TraceStore.SpanDto(1, 0, "spring.ai.tool", 1, 5, 50, null, ordered("spring.ai.tool.definition.name", "getOrderStatus")),
                new TraceStore.SpanDto(2, 1, "okhttp.requests", 2, 10, 20, null, ordered("host", "internal.example", "status", "200")),
                new TraceStore.SpanDto(3, 0, "gen_ai.client.operation", 1, 100, 300, null, ordered("gen_ai.system", "anthropic", "gen_ai.request.model", "m")));
        String e = ApiJournal.format(call(null, null, "text/plain", "hi"), withCalls(CTRL, spans), SIMPLE);
        assertThat(e).contains("Tool getOrderStatus").contains("Claude m").doesNotContain("phases");
    }

    @Test
    void everyEntryNamesTheSelectedEngineEvenWithoutAModelStep() {
        var base = call(null, null, "application/json", "{}");
        for (var e : Map.of("springai", "Spring AI (selected)", "plain", "plain Java (selected)", "sdk", "official SDK (selected)").entrySet()) {
            var c = new ApiJournal.Call(base.traceId(), base.at(), base.method(), base.path(), base.query(), base.client(), base.status(), base.durationMs(),
                    base.streamed(), base.error(), base.requestType(), base.requestBody(), base.requestBytes(), base.responseType(), base.responseBody(), base.responseBytes(), e.getKey());
            assertThat(ApiJournal.format(c, null, SIMPLE)).contains("engine   : " + e.getValue());
            assertThat(ApiJournal.format(c, null, S)).contains("engine").contains(e.getValue());
        }
    }

    @Test
    void anAppWithoutAnEngineSwitchPrintsNoEngineLine() {
        assertThat(ApiJournal.format(call(null, null, "application/json", "{}"), null, SIMPLE)).doesNotContain("engine ");
    }

    @Test
    void aCachedModelStepSaysHowMuchOfItsInputCameFromTheCache() {
        var spans = List.of(new TraceStore.SpanDto(1, 0, "gen_ai.client.operation", 0, 0, 1000, null,
                ordered2("gen_ai.system", "anthropic", "gen_ai.request.model", "m", "app.llm.engine", "plain", "gen_ai.usage.input_tokens", "2615", "gen_ai.usage.output_tokens", "4",
                        "gen_ai.usage.cache_read.input_tokens", "2600", "gen_ai.usage.cache_creation.input_tokens", "11")));
        var c = new ApiJournal.Call("a1b2c3d4", Instant.now(), "GET", "/chat", "q=x", "c", 200, 1000, false, null,
                null, new byte[0], 0, "text/plain", "ok".getBytes(StandardCharsets.UTF_8), 2);
        assertThat(ApiJournal.format(c, trace(spans, List.of()), SIMPLE)).contains("2615 in / 4 out tokens   (2600 read from cache, 11 written to cache)");
        var none = List.of(new TraceStore.SpanDto(1, 0, "gen_ai.client.operation", 0, 0, 1000, null,
                ordered2("gen_ai.system", "openai", "gen_ai.request.model", "m", "app.llm.engine", "plain", "gen_ai.usage.input_tokens", "10", "gen_ai.usage.output_tokens", "4",
                        "gen_ai.usage.cache_read.input_tokens", "0")));
        assertThat(ApiJournal.format(c, trace(none, List.of()), SIMPLE)).doesNotContain("cache");
    }
}
