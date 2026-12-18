package com.aiengineering.trace;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The filter must write exactly one journal entry per call, at the right moment, without disturbing the call itself. */
class RequestTraceFilterJournalTest {

    private final ListAppender<ILoggingEvent> entries = new ListAppender<>();
    private final Logger journalLogger = (Logger) LoggerFactory.getLogger(ApiJournal.LOGGER_NAME);
    private final TraceStore store = new TraceStore();

    @BeforeEach
    void attach() { entries.start(); journalLogger.addAppender(entries); }

    @AfterEach
    void detach() { journalLogger.detachAppender(entries); }

    private List<String> messages() { return entries.list.stream().map(ILoggingEvent::getFormattedMessage).toList(); }

    private static MockHttpServletRequest post(String path, String json) {
        var r = new MockHttpServletRequest("POST", path);
        r.setContentType("application/json");
        r.setContent(json.getBytes(StandardCharsets.UTF_8));
        r.setRemoteAddr("10.1.2.3");
        r.setAsyncSupported(true);
        return r;
    }

    @Test
    void plainCallWritesOneEntryWithBodiesStatusAndTheSameTraceIdAsTheHeader() throws Exception {
        var filter = new RequestTraceFilter(store);
        var req = post("/lab/count", "{\"text\":\"hello\"}");
        var res = new MockHttpServletResponse();
        filter.doFilter(req, res, (rq, rs) -> {
            String body = new String(rq.getInputStream().readAllBytes(), StandardCharsets.UTF_8); // the app must still be able to read the body
            ((HttpServletResponse) rs).setStatus(201);
            rs.setContentType("application/json");
            rs.getOutputStream().write(("{\"echo\":" + body + "}").getBytes(StandardCharsets.UTF_8));
        });
        assertThat(res.getContentAsString()).isEqualTo("{\"echo\":{\"text\":\"hello\"}}"); // client got the exact bytes
        assertThat(messages()).hasSize(1);
        String e = messages().get(0);
        assertThat(e).contains("trace " + res.getHeader("X-Trace-Id"), ">> POST /lab/count   201 OK", "asked    : {\"text\":\"hello\"}",
                "answered : {\"echo\":{\"text\":\"hello\"}}").doesNotContain("(streamed)");
        assertThat(store.get(res.getHeader("X-Trace-Id")).toDto().status()).isEqualTo(201);
    }

    @Test
    void streamedCallIsWrittenOnlyWhenTheStreamEndsAndPiecesReachTheClientImmediately() throws Exception {
        var filter = new RequestTraceFilter(store);
        var req = post("/chat/stream", "");
        var res = new MockHttpServletResponse();
        filter.doFilter(req, res, (rq, rs) -> {
            rq.startAsync(rq, rs);
            rs.setContentType("text/event-stream");
            rs.getOutputStream().write("data: one\n\n".getBytes(StandardCharsets.UTF_8));
            rs.flushBuffer();
        });
        assertThat(res.getContentAsString()).isEqualTo("data: one\n\n"); // delivered although the call is not finished
        assertThat(messages()).as("nothing is written while the stream is still open").isEmpty();
        assertThat(store.get(res.getHeader("X-Trace-Id")).toDto().finished()).isFalse();

        // later, from another thread, the stream goes on and ends
        var async = req.getAsyncContext();
        ((HttpServletResponse) async.getResponse()).getOutputStream().write("data: two\n\n".getBytes(StandardCharsets.UTF_8));
        async.complete();

        assertThat(messages()).hasSize(1);
        assertThat(messages().get(0)).contains("(streamed)", "answered : one" + "two");
        assertThat(store.get(res.getHeader("X-Trace-Id")).toDto().finished()).isTrue();
    }

    @Test
    void failedCallIsRecordedAsServerErrorAndTheExceptionStillPropagates() {
        var filter = new RequestTraceFilter(store);
        var req = post("/chat", "{}");
        var res = new MockHttpServletResponse();
        assertThatThrownBy(() -> filter.doFilter(req, res, (rq, rs) -> { throw new IllegalStateException("provider down"); }))
                .hasMessageContaining("provider down");
        assertThat(messages()).hasSize(1);
        assertThat(messages().get(0)).contains("500 SERVER ERROR", "failed   :", "[IllegalStateException: provider down]");
    }

    @Test
    void aBodyTheApplicationNeverReadIsSaidToBeUnreadNotCut() {
        var filter = new RequestTraceFilter(store);
        assertThatThrownBy(() -> filter.doFilter(post("/chat", "{}"), new MockHttpServletResponse(), (rq, rs) -> { throw new IllegalStateException("early"); }));
        assertThat(messages().get(0)).contains("asked    : (body not read by the application)");
    }

    @Test
    void switchedOffWritesNothingAndLeavesBodiesAlone() throws Exception {
        var filter = new RequestTraceFilter(store, new ApiJournal.Settings(false, 4000, false, false));
        var res = new MockHttpServletResponse();
        filter.doFilter(post("/chat", "{}"), res, (rq, rs) -> rs.getOutputStream().write("ok".getBytes(StandardCharsets.UTF_8)));
        assertThat(res.getContentAsString()).isEqualTo("ok");
        assertThat(messages()).isEmpty();
    }

    @Test
    void detailedStyleKeepsTheFullBlock() throws Exception {
        var filter = new RequestTraceFilter(store, new ApiJournal.Settings(true, 4000, false, true));
        filter.doFilter(post("/chat", "{}"), new MockHttpServletResponse(), (rq, rs) -> rs.getOutputStream().write("ok".getBytes(StandardCharsets.UTF_8)));
        assertThat(messages().get(0)).contains("API CALL trace=", "client  : 10.1.2.3", "steps   : none");
    }

    @Test
    void teeKeepsOnlyTheFirstBytesButCountsAll() throws Exception {
        var inner = new MockHttpServletResponse();
        var tee = new TeeResponse(inner, 5);
        tee.getOutputStream().write("0123456789".getBytes(StandardCharsets.UTF_8));
        assertThat(inner.getContentAsString()).isEqualTo("0123456789");
        assertThat(new String(tee.captured(), StandardCharsets.UTF_8)).isEqualTo("01234");
        assertThat(tee.totalBytes()).isEqualTo(10);
    }

    @Test
    void teeAlsoCapturesWhatIsWrittenThroughAWriter() throws Exception {
        var inner = new MockHttpServletResponse();
        inner.setCharacterEncoding("UTF-8");
        var tee = new TeeResponse(inner, 100);
        tee.getWriter().write("h\u00e9llo");
        tee.getWriter().flush();
        assertThat(inner.getContentAsString()).isEqualTo("h\u00e9llo");
        assertThat(new String(tee.captured(), StandardCharsets.UTF_8)).isEqualTo("h\u00e9llo");
    }
}
