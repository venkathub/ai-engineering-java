package com.aiengineering.llm.fallback;

import com.aiengineering.plainllm.model.ModelFallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Retired-model recovery for a stream, shared by the Claude and OpenAI decorators.
 * <ul>
 *   <li><b>What</b>: a retired model normally fails before the first piece of text; the stream is then opened again once on the replacement
 *       and the reader notices nothing.</li>
 *   <li><b>Late failure</b>: if the error arrives after text was already sent, the stream is NOT restarted (the reader would see the first
 *       words twice, or two models' answers glued together). The error is passed on unchanged, but the model is still replaced, so the
 *       very next request works instead of failing once more.</li>
 *   <li><b>Cost</b>: nothing on success; on an error that is not a "model gone" answer {@link ModelFallback#recover} returns false at once
 *       without listing models.</li>
 * </ul>
 */
final class StreamRecovery {
    private static final Logger LOG = LoggerFactory.getLogger("lab.models");

    private StreamRecovery() {}

    static <T> Flux<T> of(ModelFallback fallback, Supplier<Flux<T>> open) {
        return Flux.defer(() -> {
            String used = fallback.modelNow();
            AtomicBoolean emitted = new AtomicBoolean();
            return open.get()
                    .doOnNext(c -> emitted.set(true))
                    .onErrorResume(e -> {
                        boolean recovered = fallback.recover(used, e);
                        if (!emitted.get()) return recovered ? open.get() : Flux.error(e);
                        if (recovered) LOG.warn("The stream on '{}' failed after text was sent, so it was not restarted (words would repeat); the model was replaced for the next request.", used);
                        return Flux.error(e);
                    });
        });
    }
}
