package com.aiengineering.trace;

import org.slf4j.MDC;

import java.util.function.Supplier;

/**
 * Records ONE call into the API journal's "flow", for code that Spring cannot wrap in a proxy.
 *
 * <ul>
 *   <li><b>What</b>: runs a piece of code and notes class, method, duration and failure under the current trace id, nested by who-called-whom.</li>
 *   <li><b>Why</b>: {@link CodeTraceBeanPostProcessor} only sees Spring beans. A call that does not pass through a bean (a JDK proxy built by a
 *       static factory, or a step INSIDE one method, which Spring AOP never sees) is invisible unless it reports itself here.</li>
 *   <li><b>When</b>: only while a traced API call is running (a trace id is in the logging MDC); otherwise the code just runs.</li>
 *   <li><b>Who</b>: {@link CodeTracer} (every wrapped bean) and any code that calls {@link #record} by hand.</li>
 *   <li><b>Which</b>: names and timings only, never arguments or return values.</li>
 * </ul>
 */
public final class CallRecorder {

    /** The code to run and time. May throw anything; it is rethrown unchanged. */
    @FunctionalInterface
    public interface Body {
        Object run() throws Throwable;
    }

    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    private final Supplier<TraceStore> store;

    CallRecorder(Supplier<TraceStore> store) { this.store = store; }

    /**
     * Runs {@code body} and records it as {@code type.method} under the current trace.
     * @param returnType the declared return type; a stream (Flux/Mono) is marked, because its real work happens after the method returns
     */
    public Object record(String type, String method, Class<?> returnType, Body body) throws Throwable {
        String traceId = MDC.get("traceId");
        TraceStore.Trace trace = traceId == null ? null : store.get().get(traceId);
        if (trace == null) return body.run();

        int[] depth = DEPTH.get();
        TraceStore.Frame frame = trace.startFrame(type, method, depth[0]);
        depth[0]++;
        long t0 = System.nanoTime();
        String error = null;
        try {
            return body.run();
        } catch (Throwable e) {
            error = e.getClass().getSimpleName() + ": " + trim(e.getMessage(), 160);
            throw e;
        } finally {
            depth[0]--;
            if (frame != null) frame.stop((System.nanoTime() - t0) / 1_000_000, returnType != null && isStream(returnType), error);
        }
    }

    /** True for Flux/Mono/Publisher: the method returns at once and the real work happens while the stream is read. */
    static boolean isStream(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            if (c.getName().equals("org.reactivestreams.Publisher")) return true;
            for (Class<?> i : c.getInterfaces()) if (isStream(i)) return true;
        }
        return false;
    }

    static String trim(String s, int max) {
        if (s == null) return "";
        String one = s.replace('\n', ' ').replace('\r', ' ');
        return one.length() > max ? one.substring(0, max) + "..." : one;
    }
}
