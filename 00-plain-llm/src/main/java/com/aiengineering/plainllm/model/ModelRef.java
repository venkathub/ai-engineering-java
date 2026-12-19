package com.aiengineering.plainllm.model;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * The model one provider uses right now, shared by its engine clients.
 * <ul>
 *   <li><b>What</b>: starts as the configured model and changes only when a retired model is replaced (automatically, or by you) .</li>
 *   <li><b>Why shared</b>: Spring AI, plain Java and the official SDK each hold a client for the same provider. They all read this on every
 *       call, so one recovery fixes all of them and a later engine switch does not go back to the retired name.</li>
 *   <li><b>Visible by design</b>: a change is never silent. {@link #notice()} says what changed and why; {@link #suggestion()} holds a proposed
 *       replacement that was NOT applied (suggest mode). Both appear in the log, on the provider card and in {@code /lab/models/status}.</li>
 *   <li><b>Remembered</b>: with a state file, a replacement survives a restart. It is stored per configured model, so changing the configured
 *       model ignores the old entry, and {@link #reset()} forgets it.</li>
 * </ul>
 */
public final class ModelRef implements Supplier<String> {
    private static final Logger LOG = LoggerFactory.getLogger("lab.models");

    private final String provider;
    private final String configured;
    private final AtomicReference<String> current;
    private final Path stateFile;                 // null = in memory only
    private volatile String notice;
    private volatile String suggestion;

    public ModelRef(String provider, String configured) {
        this(provider, configured, null);
    }

    public ModelRef(String provider, String configured, Path stateFile) {
        this.provider = provider;
        this.configured = configured;
        this.stateFile = stateFile;
        String saved = stateFile == null ? null : load().getProperty(key());
        this.current = new AtomicReference<>(saved == null || saved.isBlank() ? configured : saved);
        if (!configured.equals(current.get())) {
            this.notice = "'" + configured + "' was replaced by '" + current.get() + "' in an earlier run (remembered in " + stateFile
                    + "). Reset it with POST /lab/models/reset if " + provider + " offers '" + configured + "' again.";
        }
    }

    @Override public String get() { return current.get(); }

    public String provider() { return provider; }

    public String configured() { return configured; }

    public boolean replaced() { return !configured.equals(current.get()); }

    /** Null while the configured model is in use. */
    public String notice() { return notice; }

    /** A replacement that was proposed but not applied (suggest mode), or null. */
    public String suggestion() { return suggestion; }

    /** Atomically replaces {@code expected} (the model that just failed) so two racing calls do not switch twice. */
    public boolean replace(String expected, String successor, String why) { return replace(expected, successor, why, true); }

    /** @param sameKind false when the successor is a different kind of model (last-resort pick): the notice then says so */
    public boolean replace(String expected, String successor, String why, boolean sameKind) { return replace(expected, successor, why, sameKind, List.of()); }

    /** @param newer newer tiered models of the family that were not picked automatically; named in the notice so the caller can choose one */
    public boolean replace(String expected, String successor, String why, boolean sameKind, List<String> newer) {
        if (!current.compareAndSet(expected, successor)) return false;
        this.suggestion = null;
        this.notice = "'" + expected + "' is no longer available on " + provider + " (" + why + "); using '" + successor + "', "
                + (sameKind ? "the newest of the same kind in its model list."
                            : "the newest plain model of its family: the provider offers no model of the same kind, so behaviour and price may differ.")
                + (newer.isEmpty() ? "" : " Newer models of the family are offered (" + String.join(", ", newer) + "): the provider decides which tier replaces which, so none was picked.")
                + " To choose yourself, set the model (or fallbacks) in configuration.";
        save(successor);
        return true;
    }

    /** Records a proposed replacement without using it. */
    public void suggest(String retired, String successor) { suggest(retired, successor, List.of()); }

    public void suggest(String retired, String successor, List<String> newer) {
        this.suggestion = "'" + retired + "' looks retired on " + provider + ". Suggested replacement: '" + successor + "'."
                + (newer.isEmpty() ? "" : " Newer tiered models are also offered: " + String.join(", ", newer) + ".")
                + " Apply it with POST /lab/models/use, or switch lab.models.mode to auto.";
    }

    /** You chose the model yourself (for example to accept a suggestion). */
    public void use(String model) {
        String before = current.getAndSet(model);
        this.suggestion = null;
        this.notice = before.equals(model) ? this.notice : "Model set to '" + model + "' by you (was '" + before + "').";
        save(model);
    }

    /** Back to the configured model; forgets any remembered replacement. */
    public void reset() {
        current.set(configured);
        this.notice = null;
        this.suggestion = null;
        save(null);
    }

    // ---- remembered replacements -------------------------------------------------------------

    private String key() { return provider + "|" + configured; }

    private Properties load() {
        Properties p = new Properties();
        if (stateFile != null && Files.isRegularFile(stateFile)) {
            try (InputStream in = Files.newInputStream(stateFile)) {
                p.load(in);
            } catch (IOException | IllegalArgumentException e) {
                LOG.warn("could not read {}: {}", stateFile, e.toString());
            }
        }
        return p;
    }

    /** Never throws: remembering is a convenience, a full disk must not break a model call. */
    private synchronized void save(String model) {
        if (stateFile == null) return;
        try {
            Properties p = load();
            if (model == null || model.equals(configured)) p.remove(key()); else p.setProperty(key(), model);
            if (stateFile.getParent() != null) Files.createDirectories(stateFile.getParent());
            Path tmp = Files.createTempFile(stateFile.getParent() == null ? Path.of(".") : stateFile.getParent(), "models", ".tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) {
                p.store(out, "Models replaced because a provider retired them. Delete this file (or POST /lab/models/reset) to start from the configuration.");
            }
            Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            LOG.warn("could not remember the model choice in {}: {}", stateFile, e.toString());
        }
    }
}
