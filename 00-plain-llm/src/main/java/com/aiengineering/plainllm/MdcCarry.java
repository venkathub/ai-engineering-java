package com.aiengineering.plainllm;

import org.slf4j.MDC;

import java.util.Map;
import java.util.function.Consumer;

/**
 * Carries the logging context (the trace id) from the request thread onto a worker thread.
 * <ul>
 *   <li><b>Why</b>: a streamed answer is produced on another thread. Without the trace id there, the trace and the API journal record nothing
 *       for that model call (no model step, no "What the model received").</li>
 *   <li><b>How</b>: call {@link #wrap} on the request thread (it copies the context now); the returned consumer sets it for the duration of
 *       the work and puts the worker thread back the way it was.</li>
 * </ul>
 */
public final class MdcCarry {
    private MdcCarry() {}

    public static <T> Consumer<T> wrap(Consumer<T> work) {
        Map<String, String> captured = MDC.getCopyOfContextMap();
        return arg -> {
            Map<String, String> before = MDC.getCopyOfContextMap();
            if (captured != null) MDC.setContextMap(captured); else MDC.clear();
            try {
                work.accept(arg);
            } finally {
                if (before != null) MDC.setContextMap(before); else MDC.clear();
            }
        };
    }
}
