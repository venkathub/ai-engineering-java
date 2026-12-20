package com.aiengineering.tool_calling.application;

import com.aiengineering.tool_calling.domain.model.ToolFailure;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs a call to an outside service and gives up after a fixed time.
 * <ul>
 *   <li><b>Why</b>: a tool that waits forever holds the whole request, and the user, with it. A model call is already slow; a tool
 *       must not add an open-ended wait.</li>
 *   <li><b>How</b>: the call runs on a virtual thread; the caller waits for the result at most the limit, then interrupts it.</li>
 *   <li><b>What the model hears</b>: a {@link ToolFailure} saying the service did not answer in time. It can tell the customer or
 *       try something else.</li>
 * </ul>
 */
public final class TimeLimit {
    private TimeLimit() {}

    private static final ExecutorService WORKERS = Executors.newVirtualThreadPerTaskExecutor();

    public static <T> T call(String what, long millis, Callable<T> work) {
        Future<T> future = WORKERS.submit(work);
        try {
            return future.get(millis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException slow) {
            future.cancel(true);
            throw new ToolFailure(what + " did not answer within " + millis + " ms.");
        } catch (InterruptedException interrupted) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new ToolFailure(what + " was interrupted.");
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof ToolFailure known) throw known;
            if (failed.getCause() instanceof RuntimeException other) throw other;
            throw new IllegalStateException(failed.getCause());
        }
    }
}
