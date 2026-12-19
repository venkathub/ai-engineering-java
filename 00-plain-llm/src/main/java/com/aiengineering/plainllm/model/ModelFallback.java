package com.aiengineering.plainllm.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Recovers from a retired model: asks the provider what it offers now and, depending on the {@link Mode}, moves the shared {@link ModelRef}
 * to the best match or only proposes it.
 * <ul>
 *   <li><b>When</b>: only after a call failed with a clear "model not found" error (see {@link ModelGone}). It never runs on success,
 *       so a healthy provider costs nothing extra.</li>
 *   <li><b>How</b>: the caller retries once if {@link #recover} returns true. It lists the provider's models (one extra GET) and picks with
 *       {@link ModelSuccessor}. If the list cannot be read or nothing fits, it returns false and the caller reports the original error.</li>
 *   <li><b>Modes</b> ({@code lab.models.mode}): {@code auto} replaces and retries; {@code suggest} only records the proposal (the original error is
 *       shown and you apply it); {@code off} does nothing.</li>
 * </ul>
 */
public final class ModelFallback {
    private static final Logger LOG = LoggerFactory.getLogger("lab.models");

    public enum Mode {
        AUTO, SUGGEST, OFF;

        public static Mode parse(String s) {
            if (s == null || s.isBlank()) return AUTO;
            try {
                return valueOf(s.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("lab.models.mode must be auto, suggest or off (got '" + s + "')");
            }
        }
    }

    private final ModelRef ref;
    private final Supplier<List<String>> lister;
    private final List<String> explicit;
    private final Mode mode;

    public ModelFallback(ModelRef ref, Supplier<List<String>> lister, List<String> explicit, Mode mode) {
        this.ref = ref;
        this.lister = lister;
        this.explicit = explicit == null ? List.of() : List.copyOf(explicit);
        this.mode = mode == null ? Mode.AUTO : mode;
    }

    public ModelRef ref() { return ref; }

    /** The model to remember before a call, to hand back to {@link #recover}. */
    public String modelNow() { return ref.get(); }

    /**
     * @param modelUsed the model this call was made with, read BEFORE the call: if the shared model has moved on since, another call already
     *                  replaced it and this one only has to retry (replacing again from a stale failure would move the model backwards)
     * @return true when the caller should retry once (the model was switched by this call or a racing one)
     */
    public boolean recover(String modelUsed, Throwable failure) {
        if (mode == Mode.OFF || !ModelGone.looksRetired(failure)) return false;
        if (!ref.get().equals(modelUsed)) return true;
        try {
            List<String> available = lister.get();
            String successor = ModelSuccessor.pick(modelUsed, available, explicit);
            if (successor == null) {
                LOG.warn("{}: model '{}' looks retired but the provider's list holds no usable replacement", ref.provider(), modelUsed);
                return false;
            }
            if (mode == Mode.SUGGEST) {
                ref.suggest(modelUsed, successor, ModelSuccessor.newerTiers(successor, available));
                LOG.warn("{}", ref.suggestion());
                return false;
            }
            if (ref.replace(modelUsed, successor, "the provider answered that it does not exist", ModelSuccessor.sameKind(modelUsed, successor), ModelSuccessor.newerTiers(successor, available))) LOG.warn("{}", ref.notice());
            return !ref.get().equals(modelUsed);
        } catch (RuntimeException e) {
            LOG.warn("{}: could not read the model list to replace '{}': {}", ref.provider(), modelUsed, e.toString());
            return false;
        }
    }
}
