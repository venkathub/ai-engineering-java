package com.aiengineering.trace;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.Charset;

/**
 * A response that passes every byte straight through AND keeps a copy of the first few KB for the API journal.
 *
 * <ul>
 *   <li><b>What</b>: a "tee" (like the plumbing part): bytes go to the client unchanged, a bounded copy goes to memory.</li>
 *   <li><b>Why</b>: Spring's own {@code ContentCachingResponseWrapper} holds the WHOLE body until the end. That would silently
 *       break streaming (Server-Sent Events): the browser would see nothing until the model finished.</li>
 *   <li><b>When</b>: for every logged API call. <b>Where</b>: wraps the response inside {@link RequestTraceFilter}.</li>
 *   <li><b>Which</b>: at most {@code limit} bytes are copied; the total size is still counted exactly.</li>
 *   <li><b>How</b>: overrides {@code getOutputStream()} and {@code getWriter()} (the two ways a servlet writes a body).</li>
 * </ul>
 */
final class TeeResponse extends HttpServletResponseWrapper {

    private final int limit;
    private final ByteArrayOutputStream copy = new ByteArrayOutputStream();
    private long total;
    private ServletOutputStream stream;
    private PrintWriter writer;

    TeeResponse(HttpServletResponse response, int limit) {
        super(response);
        this.limit = Math.max(limit, 0);
    }

    byte[] captured() { return copy.toByteArray(); }

    long totalBytes() { return total; }

    @Override
    public ServletOutputStream getOutputStream() throws IOException {
        if (writer != null) throw new IllegalStateException("getWriter() was already called");
        if (stream == null) stream = new Tee(super.getOutputStream());
        return stream;
    }

    @Override
    public PrintWriter getWriter() throws IOException {
        if (writer == null) {
            if (stream != null) throw new IllegalStateException("getOutputStream() was already called");
            String enc = getCharacterEncoding();
            writer = new PrintWriter(new OutputStreamWriter(new Tee(super.getOutputStream()), enc == null ? Charset.defaultCharset().name() : enc), false);
        }
        return writer;
    }

    private final class Tee extends ServletOutputStream {
        private final ServletOutputStream out;

        Tee(ServletOutputStream out) { this.out = out; }

        @Override public void write(int b) throws IOException {
            out.write(b);
            keep(new byte[]{(byte) b}, 0, 1);
        }

        @Override public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
            keep(b, off, len);
        }

        @Override public void flush() throws IOException { out.flush(); }
        @Override public void close() throws IOException { out.close(); }
        @Override public boolean isReady() { return out.isReady(); }
        @Override public void setWriteListener(WriteListener l) { out.setWriteListener(l); }

        private void keep(byte[] b, int off, int len) {
            total += len;
            int room = limit - copy.size();
            if (room > 0) copy.write(b, off, Math.min(room, len));
        }
    }
}
