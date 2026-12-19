package com.aiengineering.plainllm.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Picks the replacement for a retired model from the provider's own live model list.
 * <ul>
 *   <li><b>What</b>: given {@code gpt-4o-mini} and the ids the provider offers today, returns the newest model of the SAME kind
 *       (here the newest "mini", for example {@code gpt-5.4-mini}).</li>
 *   <li><b>Why</b>: model names are retired every few months. Hard-coding "gpt-4o-mini maps to X" would itself go stale, and inventing
 *       names is worse. The provider's list is the only truthful source, so the rule works on the shape of the names.</li>
 *   <li><b>How</b>: an id is split into <i>words</i> (gpt, mini, flash, sonnet) and a <i>version</i> (the numbers in order: 4o is 4, 5.4 is 5.4,
 *       claude-3-5 is 3.5). A candidate must have exactly the same words and the same vendor prefix ({@code deepseek/}), must not be a dated
 *       snapshot ({@code -2025-11-13}), and must be newer; the newest wins. If nothing is newer, the closest older one is used.
 *       Variants such as {@code -free}, {@code -transcribe} or {@code -codex} add a word, so they never match by accident.</li>
 *   <li><b>Last resort</b>: when the provider no longer offers ANY model of that kind (gpt-4-turbo has no "turbo" left), the newest plain model of
 *       the same vendor family is used instead (the newest bare {@code gpt-N}). It is a different kind of model, so {@link #sameKind} tells
 *       the caller to say so in the notice. Families with no plain model (claude-sonnet has no bare "claude") still get no swap.</li>
 *   <li><b>Limit</b>: this is a naming heuristic, not knowledge of what the vendor recommends. Behaviour and price can differ, so the swap
 *       is always reported (see {@link ModelRef#notice()}); pin a model, or list explicit fallbacks, in configuration to override it.</li>
 * </ul>
 */
public final class ModelSuccessor {
    private ModelSuccessor() {}

    /** Parsed model id: vendor prefix, word set, version numbers, and whether it is a dated snapshot. */
    record Parsed(String vendor, Set<String> words, List<Integer> version, boolean snapshot) {}

    static Parsed parse(String id) {
        String s = id.toLowerCase(Locale.ROOT).strip();
        int slash = s.lastIndexOf('/');
        String vendor = slash < 0 ? "" : s.substring(0, slash);
        String name = slash < 0 ? s : s.substring(slash + 1);
        Set<String> words = new TreeSet<>();
        List<Integer> version = new ArrayList<>();
        boolean snapshot = false;
        for (String t : name.split("[-_:]")) {
            if (t.isEmpty() || t.equals("latest")) continue;                // "claude-3-5-sonnet-latest" is the alias of the same kind as claude-3-5-sonnet
            if (t.matches("\\d{4,}")) { snapshot = true; break; }          // 20241022, 2025-11-13, 1214: a dated snapshot, everything after is the date
            if (t.matches("v?\\d+(\\.\\d+)*[a-z]?")) {                     // 5, 4o, v4.1, 5.4
                String digits = t.replaceAll("^v", "").replaceAll("[a-z]$", "");
                for (String n : digits.split("\\.")) version.add(Integer.parseInt(n));
            } else {
                words.add(t);
            }
        }
        return new Parsed(vendor, words, version, snapshot);
    }

    static int compare(List<Integer> a, List<Integer> b) {
        for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
            int x = i < a.size() ? a.get(i) : 0, y = i < b.size() ? b.get(i) : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    /**
     * @param explicit models to try first, in order, if the provider offers them (configuration beats the heuristic)
     * @return the replacement id, or null when the list holds nothing that fits (the caller then keeps the original error)
     */
    public static String pick(String retired, Collection<String> available, List<String> explicit) {
        if (retired == null || retired.isBlank() || available == null || available.isEmpty()) return null;
        for (String e : explicit == null ? List.<String>of() : explicit) {
            if (available.contains(e) && !e.equals(retired)) return e;
        }
        Parsed old = parse(retired);
        List<String> same = available.stream().filter(c -> !c.equals(retired)).filter(c -> {
            Parsed p = parse(c);
            return p.vendor().equals(old.vendor()) && p.words().equals(old.words()) && (!p.snapshot() || old.snapshot());
        }).toList();
        // The plain alias (gpt-5.5) beats a dated snapshot of the same version (gpt-5.5-2026-04-23): the alias follows the vendor's updates.
        Comparator<String> best = Comparator.<String, List<Integer>>comparing(c -> parse(c).version(), ModelSuccessor::compare)
                .thenComparing(c -> parse(c).snapshot() ? 0 : 1);
        var newer = same.stream().filter(c -> compare(parse(c).version(), old.version()) > 0).max(best);
        if (newer.isPresent()) return newer.get();
        if (!same.isEmpty()) return same.stream().max(best).orElse(null);  // nothing newer: the closest older sibling
        return lastResort(retired, old, available, best);
    }

    /** True when {@code successor} has the same words and vendor as {@code retired}; false for a last-resort pick. */
    public static boolean sameKind(String retired, String successor) {
        Parsed a = parse(retired), b = parse(successor);
        return a.vendor().equals(b.vendor()) && a.words().equals(b.words());
    }

    /** Words that mark a variant of a model (size, purpose, modality), as opposed to a tier name such as sol or luna that is a family of its own. */
    private static final Set<String> VARIANT_WORDS = Set.of("mini", "nano", "pro", "codex", "chat", "search", "api", "transcribe", "tts", "realtime",
            "audio", "image", "preview", "instruct", "turbo", "diarize", "healthcare", "cyber", "live", "flash", "lite", "deep", "research", "vision",
            "max", "completions", "omni", "free", "thinking", "reasoning", "embedding", "moderation", "computer", "use", "oss", "customtools");

    /**
     * Newer models of the same family that carry one extra TIER word (gpt-6.2-sol, gpt-6.3-astra) and so are never picked automatically: which
     * tier replaces a model is the vendor's call, not something a name can tell. Returned (newest first, at most three) so the notice can offer them.
     */
    public static List<String> newerTiers(String successor, Collection<String> available) {
        if (successor == null || available == null) return List.of();
        Parsed base = parse(successor);
        return available.stream().filter(c -> {
            Parsed p = parse(c);
            if (!p.vendor().equals(base.vendor()) || p.snapshot() || p.version().isEmpty() || compare(p.version(), base.version()) <= 0) return false;
            if (p.words().size() != base.words().size() + 1 || !p.words().containsAll(base.words())) return false;
            Set<String> extra = new TreeSet<>(p.words()); extra.removeAll(base.words());
            return extra.stream().noneMatch(VARIANT_WORDS::contains);
        }).sorted(Comparator.<String, List<Integer>>comparing(c -> parse(c).version(), ModelSuccessor::compare).reversed().thenComparing(Comparator.naturalOrder()))
                .limit(3).toList();
    }

    /** No model of the same kind is left: the newest plain, undated model of the family (first word of the id), e.g. gpt-4-turbo gives gpt-5.5. */
    private static String lastResort(String retired, Parsed old, Collection<String> available, Comparator<String> best) {
        String name = retired.toLowerCase(Locale.ROOT).strip();
        name = name.substring(name.lastIndexOf('/') + 1);
        String family = name.split("[-_:]")[0];
        if (family.isEmpty() || family.matches("v?\\d.*")) return null;
        return available.stream().filter(c -> !c.equals(retired)).filter(c -> {
            Parsed p = parse(c);
            return p.vendor().equals(old.vendor()) && p.words().equals(Set.of(family)) && !p.snapshot() && !p.version().isEmpty();
        }).max(best).orElse(null);
    }
}
